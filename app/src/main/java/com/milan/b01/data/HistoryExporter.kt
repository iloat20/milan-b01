package com.milan.b01.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 把本地车况采样导出成 CSV，便于在电脑上做长期统计。 */
object HistoryExporter {

    private const val EXPORT_DIR = "exports"
    private const val DAY_MS = 86_400_000L

    suspend fun exportCsv(context: Context, vin: String, days: Int = 60): File {
        val samples = HistoryRepository(context).exportSamples(vin, days)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val dir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
        val file = File(dir, "milan-status-$stamp.csv")
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        file.bufferedWriter().use { writer ->
            writer.appendLine("time,soc,charging,range_km,odometer_km")
            samples.forEach { sample ->
                writer.appendLine(
                    listOf(
                        format.format(Date(sample.atMs)),
                        sample.soc.toString(),
                        sample.charging.toString(),
                        sample.rangeKm?.toString() ?: "",
                        sample.odometerKm?.toString() ?: "",
                    ).joinToString(","),
                )
            }
        }
        return file
    }

    /** 生成分享意图；调用方需先导出文件。 */
    fun shareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "MILAN 车况记录")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    const val MAX_DAYS = 60
    val DEFAULT_DAYS = 60
    internal val DAY_MS_CONST = DAY_MS
}
