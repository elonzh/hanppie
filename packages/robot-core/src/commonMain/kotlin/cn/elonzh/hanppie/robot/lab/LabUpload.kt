package cn.elonzh.hanppie.robot.lab

data class LabUpload(val digest: String, val runId: String, val sign: String = "", val stopFence: Long = 0L)
