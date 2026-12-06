import UIKit
import VideoToolbox
import AVFoundation
import CoreImage

final class VideoPipeline {
    let view = UIImageView()
    private let queue = DispatchQueue(label: "hanppie.video", qos: .userInteractive)
    private let slots = DispatchSemaphore(value: 4)
    private var session: VTDecompressionSession?
    private var format: CMVideoFormatDescription?
    private var sps: Data?, pps: Data?
    private var waitingForKey = true
    private var refreshReady = false
    private let lifecycleLock = NSLock()
    private var lifecycleGeneration = 0
    private var generation: Int {
        get { lifecycleLock.lock(); defer { lifecycleLock.unlock() }; return lifecycleGeneration }
        set { lifecycleLock.lock(); lifecycleGeneration = newValue; lifecycleLock.unlock() }
    }
    private var frameCallback: ((Data, Int64) -> Void)?
    private var errorCallback: ((String) -> Void)?
    private let context = CIContext()
    private let displayLock = NSLock()
    private var pendingDisplay: (pixel: CVPixelBuffer, decodedAt: CFTimeInterval, token: Int)?
    private var displayScheduled = false
    private var latest: UIImage?
    private var cacheStamp = 0.0
    private var writer: AVAssetWriter?
    private var writerInput: AVAssetWriterInput?
    private var audioInput: AVAssetWriterInput?
    private var adaptor: AVAssetWriterInputPixelBufferAdaptor?
    private var recordingURL: URL?
    private var recordingDestinationURL: URL?
    private var recordingStart = 0.0
    private var recordingRequested = false
    init() { view.contentMode = .scaleAspectFit; view.backgroundColor = .clear }
    func configure(frame: @escaping (Data, Int64) -> Void, error: @escaping (String) -> Void) {
        queue.sync {
            reset(); generation += 1
            lifecycleLock.lock()
            frameCallback = frame; errorCallback = error
            lifecycleLock.unlock()
        }
    }
    func noteDiscontinuity() {
        queue.async { [weak self] in
            guard let self else { return }
            self.waitingForKey = true
            self.refreshReady = false
        }
    }
    func receive(_ bytes: Data, refreshComplete: Bool) {
        guard slots.wait(timeout: .now()) == .success else {
            queue.async { [weak self] in
                guard let self else { return }
                self.waitingForKey = true
                self.refreshReady = false
            }
            return
        }
        queue.async { [weak self] in
            guard let self else { return }
            defer { self.slots.signal() }
            do { try self.decode(bytes, refreshComplete: refreshComplete) } catch { self.report(error) }
        }
    }
    private func decode(_ bytes: Data, refreshComplete: Bool) throws {
        var starts = [(Int, Int)]()
        let array = [UInt8](bytes)
        var index = 0
        while index + 3 < array.count {
            if array[index] == 0 && array[index + 1] == 0 {
                if array[index + 2] == 1 { starts.append((index, index + 3)); index += 3; continue }
                if array[index + 2] == 0 && array[index + 3] == 1 { starts.append((index, index + 4)); index += 4; continue }
            }
            index += 1
        }
        var avc = Data(), hasIdr = false, firstSliceIntra: Bool?
        for (offset, start) in starts.enumerated() {
            let end = offset + 1 < starts.count ? starts[offset + 1].0 : array.count
            guard start.1 < end else { continue }
            let nal = bytes.subdata(in: start.1..<end)
            let type = nal[0] & 31
            if type == 7 { if sps != nal { resetDecoder(); sps = nal } }
            else if type == 8 { if pps != nal { resetDecoder(); pps = nal } }
            else if (1...5).contains(type) {
                if type == 5 {
                    hasIdr = true
                } else if firstSliceIntra == nil {
                    let sliceType = Self.readSliceType(nal)
                    firstSliceIntra = sliceType == 2 || sliceType == 4 || sliceType == 7 || sliceType == 9
                }
                var length = UInt32(nal.count).bigEndian
                withUnsafeBytes(of: &length) { avc.append(contentsOf: $0) }; avc.append(nal)
            }
        }
        let key = hasIdr || (firstSliceIntra == true)
        guard !avc.isEmpty, let sps, let pps else { return }
        if waitingForKey && !key { return }
        waitingForKey = false
        if session == nil {
            let status = sps.withUnsafeBytes { s in pps.withUnsafeBytes { p -> OSStatus in
                let pointers = [s.baseAddress!.assumingMemoryBound(to: UInt8.self), p.baseAddress!.assumingMemoryBound(to: UInt8.self)]
                let sizes = [sps.count, pps.count]
                return pointers.withUnsafeBufferPointer { pointers in sizes.withUnsafeBufferPointer { sizes in
                    CMVideoFormatDescriptionCreateFromH264ParameterSets(allocator: kCFAllocatorDefault,
                        parameterSetCount: 2, parameterSetPointers: pointers.baseAddress!, parameterSetSizes: sizes.baseAddress!, nalUnitHeaderLength: 4, formatDescriptionOut: &format)
                } }
            } }
            guard status == noErr, let format else { throw NSError(domain: "H264", code: Int(status)) }
            var callback = VTDecompressionOutputCallbackRecord(decompressionOutputCallback: { ref, frameToken, status, _, pixel, _, _ in
                guard status == noErr, let ref, let pixel else { return }
                // Capture monotonic decode completion time immediately in the VideoToolbox output callback
                // so queue wait time is included in freshness age (R3-ARCH P1-1 / R3-UI P1-4).
                let decodedAt = CACurrentMediaTime()
                let pipeline = Unmanaged<VideoPipeline>.fromOpaque(ref).takeUnretainedValue()
                let encoded = Int(bitPattern: frameToken) - 1
                let token = encoded >> 1
                let frameRefreshComplete = (encoded & 1) != 0
                pipeline.queue.async {
                    guard pipeline.generation == token else { return }
                    if frameRefreshComplete { pipeline.refreshReady = true }
                    guard pipeline.refreshReady else { return }
                    pipeline.display(pixel, decodedAt: decodedAt)
                }
            }, decompressionOutputRefCon: Unmanaged.passUnretained(self).toOpaque())
            let decoderStatus = VTDecompressionSessionCreate(allocator: kCFAllocatorDefault, formatDescription: format,
                decoderSpecification: nil, imageBufferAttributes: [kCVPixelBufferPixelFormatTypeKey: kCVPixelFormatType_32BGRA] as CFDictionary,
                outputCallback: &callback, decompressionSessionOut: &session)
            guard decoderStatus == noErr else { throw NSError(domain: "H264", code: Int(decoderStatus)) }
        }
        var block: CMBlockBuffer?
        var sample: CMSampleBuffer?
        let count = avc.count
        guard CMBlockBufferCreateWithMemoryBlock(allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: count,
            blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: count, flags: 0, blockBufferOut: &block) == noErr,
            let block else { throw MediaError.noFrame }
        let copyStatus = avc.withUnsafeBytes { CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block, offsetIntoDestination: 0, dataLength: count) }
        guard copyStatus == noErr else { throw MediaError.noFrame }
        var length = count
        guard CMSampleBufferCreateReady(allocator: kCFAllocatorDefault, dataBuffer: block, formatDescription: format,
            sampleCount: 1, sampleTimingEntryCount: 0, sampleTimingArray: nil, sampleSizeEntryCount: 1,
            sampleSizeArray: &length, sampleBufferOut: &sample) == noErr, let sample, let session else { throw MediaError.noFrame }
        let frameToken = (generation << 1) | (refreshComplete ? 1 : 0)
        let status = VTDecompressionSessionDecodeFrame(session, sampleBuffer: sample, flags: [], frameRefcon: UnsafeMutableRawPointer(bitPattern: frameToken + 1), infoFlagsOut: nil)
        if status != noErr { resetDecoder(); throw NSError(domain: "H264", code: Int(status)) }
    }
    private func display(_ pixel: CVPixelBuffer, decodedAt: CFTimeInterval) {
        let now = CACurrentMediaTime()
        let token = generation
        if recordingRequested {
            do {
                if writer == nil { try beginWriter(pixel); recordingStart = now }
                let stamp = CMTime(seconds: now - recordingStart, preferredTimescale: 60_000)
                if writerInput?.isReadyForMoreMediaData == true {
                    guard adaptor?.append(pixel, withPresentationTime: stamp) == true else { throw writer?.error ?? MediaError.noFrame }
                }
            } catch {
                // Recording failures must abort only the writer without tearing down healthy live video (R3-ARCH P2-7).
                abortRecordingWriter()
            }
        }
        // Single-slot display coalescing keeps memory bounded and preserves decode-time age (R2-ARCH-5).
        displayLock.lock()
        pendingDisplay = (pixel, decodedAt, token)
        let shouldSchedule = !displayScheduled
        if shouldSchedule { displayScheduled = true }
        displayLock.unlock()
        if shouldSchedule {
            DispatchQueue.main.async { [weak self] in
                self?.drainPendingDisplay()
            }
        }
    }
    private func abortRecordingWriter() {
        recordingRequested = false
        writer?.cancelWriting()
        if let recordingURL { try? FileManager.default.removeItem(at: recordingURL) }
        writer = nil; writerInput = nil; audioInput = nil; adaptor = nil; recordingURL = nil; recordingDestinationURL = nil
    }
    private func drainPendingDisplay() {
        while true {
            displayLock.lock()
            let next = pendingDisplay
            pendingDisplay = nil
            if next == nil {
                displayScheduled = false
                displayLock.unlock()
                return
            }
            displayLock.unlock()
            guard let next, self.generation == next.token else { continue }
            guard let cg = context.createCGImage(
                CIImage(cvPixelBuffer: next.pixel),
                from: CGRect(x: 0, y: 0, width: CVPixelBufferGetWidth(next.pixel), height: CVPixelBufferGetHeight(next.pixel))
            ) else { continue }
            let image = UIImage(cgImage: cg)
            let renderNow = CACurrentMediaTime()
            displayLock.lock()
            let shouldSnapshot = renderNow - cacheStamp > 0.5
            if shouldSnapshot { cacheStamp = renderNow }
            displayLock.unlock()
            let cached = shouldSnapshot ? (image.pngData() ?? Data()) : Data()
            // Compute total age right before invoking the cross-bridge callback so PNG encoding time is included.
            let deliveredAt = CACurrentMediaTime()
            let ageMillis = max(Int64(0), Int64(((deliveredAt - next.decodedAt) * 1000.0).rounded()))
            lifecycleLock.lock()
            let callback = frameCallback
            let currentGen = lifecycleGeneration
            lifecycleLock.unlock()
            guard currentGen == next.token else { continue }
            self.latest = image
            self.view.image = image
            callback?(cached, ageMillis)
        }
    }
    private func beginWriter(_ pixel: CVPixelBuffer) throws {
        guard let destination = recordingDestinationURL else { throw MediaError.noFrame }
        try FileManager.default.createDirectory(at: destination.deletingLastPathComponent(), withIntermediateDirectories: true)
        let url = destination.deletingLastPathComponent().appendingPathComponent("\(destination.lastPathComponent).part")
        if FileManager.default.fileExists(atPath: url.path) { try? FileManager.default.removeItem(at: url) }
        let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: CVPixelBufferGetWidth(pixel), AVVideoHeightKey: CVPixelBufferGetHeight(pixel)])
        input.expectsMediaDataInRealTime = true
        guard writer.canAdd(input) else { throw MediaError.noFrame }
        writer.add(input)
        let audio = AVAssetWriterInput(mediaType: .audio, outputSettings: [AVFormatIDKey: kAudioFormatMPEG4AAC,
            AVSampleRateKey: 48_000, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 64_000])
        audio.expectsMediaDataInRealTime = true
        guard writer.canAdd(audio) else { throw MediaError.codecUnavailable }
        writer.add(audio); audioInput = audio
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: nil)
        guard writer.startWriting() else { throw writer.error ?? MediaError.noFrame }
        writer.startSession(atSourceTime: .zero)
        self.writer = writer; writerInput = input; self.adaptor = adaptor; recordingURL = url
    }
    func audio(_ pcm: AVAudioPCMBuffer) {
        queue.async { [weak self] in
            guard let self, self.recordingRequested, self.writer != nil, let input = self.audioInput,
                input.isReadyForMoreMediaData, pcm.frameLength > 0 else { return }
            var format: CMAudioFormatDescription?
            let description = pcm.format.streamDescription
            guard CMAudioFormatDescriptionCreate(allocator: kCFAllocatorDefault, asbd: description,
                layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &format) == noErr,
                let format else { return }
            var sample: CMSampleBuffer?
            var timing = CMSampleTimingInfo(duration: CMTime(value: 1, timescale: 48_000),
                presentationTimeStamp: CMTime(seconds: max(0, CACurrentMediaTime() - self.recordingStart), preferredTimescale: 48_000), decodeTimeStamp: .invalid)
            guard CMSampleBufferCreate(allocator: kCFAllocatorDefault, dataBuffer: nil, dataReady: false,
                makeDataReadyCallback: nil, refcon: nil, formatDescription: format, sampleCount: Int(pcm.frameLength),
                sampleTimingEntryCount: 1, sampleTimingArray: &timing, sampleSizeEntryCount: 0, sampleSizeArray: nil, sampleBufferOut: &sample) == noErr,
                let sample else { return }
            guard CMSampleBufferSetDataBufferFromAudioBufferList(sample, blockBufferAllocator: kCFAllocatorDefault,
                blockBufferMemoryAllocator: kCFAllocatorDefault, flags: 0, bufferList: pcm.audioBufferList) == noErr else { return }
            CMSampleBufferSetDataReady(sample)
            if !input.append(sample) { self.abortRecordingWriter() }
        }
    }
    func record(_ enabled: Bool, destinationPath: String?, completion: @escaping (String?, String?) -> Void) {
        queue.async { [weak self] in
            guard let self else { return }
            if enabled {
                guard let destinationPath, !destinationPath.isEmpty else {
                    DispatchQueue.main.async { completion(nil, MediaError.noFrame.localizedDescription) }
                    return
                }
                self.recordingDestinationURL = URL(fileURLWithPath: destinationPath)
                self.recordingRequested = true
                DispatchQueue.main.async { completion(destinationPath, nil) }
            } else { self.finishRecording(completion) }
        }
    }
    private func finishRecording(_ completion: @escaping (String?, String?) -> Void) {
        recordingRequested = false
        guard let writer, let url = recordingURL, let destination = recordingDestinationURL else {
            recordingDestinationURL = nil
            DispatchQueue.main.async { completion(nil, MediaError.noFrame.localizedDescription) }
            return
        }
        writerInput?.markAsFinished(); audioInput?.markAsFinished()
        self.writer = nil; writerInput = nil; audioInput = nil; adaptor = nil; recordingURL = nil; recordingDestinationURL = nil
        writer.finishWriting {
            guard writer.status == .completed else {
                try? FileManager.default.removeItem(at: url)
                DispatchQueue.main.async { completion(nil, writer.error?.localizedDescription ?? MediaError.noFrame.localizedDescription) }
                return
            }
            do {
                let fm = FileManager.default
                try fm.createDirectory(at: destination.deletingLastPathComponent(), withIntermediateDirectories: true)
                if fm.fileExists(atPath: destination.path) { try fm.removeItem(at: destination) }
                try fm.moveItem(at: url, to: destination)
                DispatchQueue.main.async { completion(destination.path, nil) }
            } catch {
                try? FileManager.default.removeItem(at: url)
                DispatchQueue.main.async { completion(nil, error.localizedDescription) }
            }
        }
    }
    func photo(destinationPath: String, completion: @escaping (String?, String?) -> Void) {
        guard let latest, let jpeg = latest.jpegData(compressionQuality: 0.95) else {
            completion(nil, MediaError.noFrame.localizedDescription)
            return
        }
        DispatchQueue.global(qos: .userInitiated).async {
            let destination = URL(fileURLWithPath: destinationPath)
            let temporary = destination.deletingLastPathComponent().appendingPathComponent("\(destination.lastPathComponent).part")
            do {
                let fm = FileManager.default
                try fm.createDirectory(at: destination.deletingLastPathComponent(), withIntermediateDirectories: true)
                try jpeg.write(to: temporary, options: .atomic)
                if fm.fileExists(atPath: destination.path) { try fm.removeItem(at: destination) }
                try fm.moveItem(at: temporary, to: destination)
                DispatchQueue.main.async { completion(destination.path, nil) }
            } catch {
                try? FileManager.default.removeItem(at: temporary)
                DispatchQueue.main.async { completion(nil, error.localizedDescription) }
            }
        }
    }
    private func report(_ error: Error) {
        lifecycleLock.lock()
        let callback = errorCallback
        lifecycleLock.unlock()
        DispatchQueue.main.async { callback?(error.localizedDescription) }
    }
    private func resetDecoder() {
        if let session { VTDecompressionSessionInvalidate(session) }
        session = nil; format = nil; waitingForKey = true; refreshReady = false
    }
    private func reset() {
        resetDecoder(); sps = nil; pps = nil
        displayLock.lock()
        pendingDisplay = nil
        cacheStamp = 0
        displayLock.unlock()
    }
    func stop() { queue.sync {
        generation += 1; reset()
        lifecycleLock.lock()
        frameCallback = nil; errorCallback = nil
        lifecycleLock.unlock()
        let token = generation
        DispatchQueue.main.async { [weak self] in guard let self, self.generation == token else { return }; self.latest = nil; self.view.image = nil }
        if recordingRequested || writer != nil { finishRecording { _, _ in } }
    } }
    deinit { resetDecoder() }

    /// Reads slice_type (second ue(v) field of slice_header) after stripping H.264 emulation-prevention bytes.
    private static func readSliceType(_ nal: Data) -> Int? {
        guard nal.count > 1 else { return nil }
        var rbsp = [UInt8]()
        rbsp.reserveCapacity(min(16, nal.count - 1))
        var zeros = 0
        for byte in nal.dropFirst() {
            if rbsp.count >= 16 { break }
            if zeros >= 2 && byte == 0x03 {
                zeros = 0
                continue
            }
            rbsp.append(byte)
            zeros = byte == 0 ? zeros + 1 : 0
        }
        var bitOffset = 0
        func readBit() -> Int? {
            let byteIndex = bitOffset >> 3
            guard byteIndex < rbsp.count else { return nil }
            let shift = 7 - (bitOffset & 7)
            bitOffset += 1
            return Int((rbsp[byteIndex] >> shift) & 1)
        }
        func readUe() -> Int? {
            var leadingZeros = 0
            while true {
                guard let bit = readBit() else { return nil }
                if bit == 1 { break }
                leadingZeros += 1
                if leadingZeros > 24 { return nil }
            }
            if leadingZeros == 0 { return 0 }
            var value = 1
            for _ in 0..<leadingZeros {
                guard let bit = readBit() else { return nil }
                value = (value << 1) | bit
            }
            return value - 1
        }
        guard readUe() != nil else { return nil } // first_mb_in_slice
        return readUe() // slice_type
    }
}
