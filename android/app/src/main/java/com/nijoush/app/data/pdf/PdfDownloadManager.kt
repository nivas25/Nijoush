package com.nijoush.app.data.pdf

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class DownloadedPdfResult(
    val displayLocation: String,
    val contentUri: Uri,
    val fileName: String,
    val byteSize: Long,
)

/**
 * Handles saving generated PDFs to public Downloads/Nijoush via MediaStore (API 29+)
 * or legacy Downloads directory (<29), plus FileProvider Open / Share / Android PrintManager.
 */
class PdfDownloadManager(private val context: Context) {

    fun fileProviderUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    suspend fun saveToDownloads(sourceFile: File, downloadFileName: String): DownloadedPdfResult =
        withContext(Dispatchers.IO) {
            require(sourceFile.exists() && sourceFile.length() > 0L) {
                "Generated PDF missing or empty: ${sourceFile.absolutePath}"
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, downloadFileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/Nijoush",
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("MediaStore.Downloads insert returned null")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                    } ?: error("Unable to open MediaStore output stream for $uri")
                    val readyValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(uri, readyValues, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                DownloadedPdfResult(
                    displayLocation = "Downloads/Nijoush/$downloadFileName",
                    contentUri = uri,
                    fileName = downloadFileName,
                    byteSize = sourceFile.length(),
                )
            } else {
                @Suppress("DEPRECATION")
                val publicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(publicRoot, "Nijoush")
                val copiedUri = runCatching {
                    targetDir.mkdirs()
                    val destFile = File(targetDir, downloadFileName)
                    FileInputStream(sourceFile).use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    Uri.fromFile(destFile) to "Downloads/Nijoush/$downloadFileName"
                }.getOrElse {
                    fileProviderUri(sourceFile) to "App Storage/$downloadFileName"
                }
                DownloadedPdfResult(
                    displayLocation = copiedUri.second,
                    contentUri = copiedUri.first,
                    fileName = downloadFileName,
                    byteSize = sourceFile.length(),
                )
            }
        }

    fun buildOpenIntent(contentUri: Uri?, fallbackFile: File): Intent {
        val targetUri = contentUri ?: fileProviderUri(fallbackFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(targetUri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(internalFile: File, shareTitle: String): Intent {
        val uri = fileProviderUri(internalFile)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, shareTitle)
            clipData = ClipData.newRawUri(shareTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, shareTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun printPdf(activityContext: Context, pdfFile: File, jobName: String) {
        val printManager = activityContext.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?,
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(pdfFile.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback?.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?,
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onWriteCancelled()
                    return
                }
                val fd = destination ?: run {
                    callback?.onWriteFailed("Missing destination descriptor")
                    return
                }
                runCatching {
                    FileInputStream(pdfFile).use { input ->
                        FileOutputStream(fd.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                }.onSuccess {
                    callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }.onFailure { err ->
                    callback?.onWriteFailed(err.message ?: "Failed to write print stream")
                }
            }
        }
        printManager.print(jobName, adapter, PrintAttributes.Builder().build())
    }
}
