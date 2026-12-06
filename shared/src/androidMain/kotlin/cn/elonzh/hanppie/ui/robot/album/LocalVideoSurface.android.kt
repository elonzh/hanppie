package cn.elonzh.hanppie.ui.robot.album

import android.graphics.BitmapFactory
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal actual fun LocalVideoSurface(path: String, playing: Boolean, startAt: Double, seekNonce: Int, modifier: Modifier,
    onPosition: (Double) -> Unit, onDuration: (Double) -> Unit, onEnded: () -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val position by rememberUpdatedState(onPosition)
    val duration by rememberUpdatedState(onDuration)
    val ended by rememberUpdatedState(onEnded)
    val error by rememberUpdatedState(onError)
    var prepared by remember(path) { mutableStateOf(false) }
    var aspectRatio by remember(path) { mutableFloatStateOf(16f / 9f) }
    var playbackStarted by remember(path) { mutableStateOf(false) }
    var poster by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        poster = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = localVideoThumbnail(path)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val view = remember(path) { VideoView(context).apply {
        setOnPreparedListener { player ->
            if (player.videoWidth > 0 && player.videoHeight > 0) {
                aspectRatio = (player.videoWidth.toFloat() / player.videoHeight.toFloat()).coerceIn(0.5f, 2.5f)
            }
            prepared = true
            duration(player.duration / 1000.0)
        }
        setOnCompletionListener { ended() }
        setOnErrorListener { _, _, _ -> error(); true }
        setVideoPath(path)
    } }
    DisposableEffect(view) { onDispose { view.stopPlayback() } }
    LaunchedEffect(view, prepared, playing, startAt, seekNonce) {
        if (prepared) {
            if (playing) {
                playbackStarted = true
                view.seekTo((startAt * 1000).toInt())
                view.start()
            } else {
                if (playbackStarted || startAt > 0.0) view.seekTo((startAt * 1000).toInt())
                view.pause()
            }
        }
    }
    LaunchedEffect(view, prepared) { while (prepared) { position(view.currentPosition / 1000.0); delay(100) } }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(aspectRatio).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            if (!playing && !playbackStarted && poster != null) {
                Image(poster!!, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
    }
}
