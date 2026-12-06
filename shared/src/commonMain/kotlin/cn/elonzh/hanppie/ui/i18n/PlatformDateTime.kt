package cn.elonzh.hanppie.ui.i18n

internal enum class DateTimeStyle { SHORT, SCRIPT_UPDATED, LOG_TIME, FILE_STAMP }

internal expect fun formatLocalDateTime(epochMillis: Long, style: DateTimeStyle): String
