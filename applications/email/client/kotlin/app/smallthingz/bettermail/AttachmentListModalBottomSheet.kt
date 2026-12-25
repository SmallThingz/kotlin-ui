package app.smallthingz.bettermail

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import smallthingz.ui.components.*
import smallthingz.ui.icons.MaterialRoundedIcon as Glyph
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density

internal class ReaderDocuments(private val ui: MainActivity) {
    private val model get() = ui.model
    private val file = ui.registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        write(it, false)
    }
    private val folder = ui.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { write(it, true) }

    fun save(part: JSONObject) {
        model.downloads = listOf(part)
        file.launch(part.getString("name"))
    }

    private fun JSONObject.mime() = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(getString("name").substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    private fun write(uri: Uri?, directory: Boolean) {
        val parts = model.downloads
        model.downloads = emptyList()
        if (uri == null || parts.isEmpty()) return
        ui.lifecycleScope.launch {
            var count = 0
            withContext(Dispatchers.IO) {
                val resolver = ui.contentResolver
                for (part in parts) runCatching {
                    val bytes = model.attachment(part)
                    val target = if (!directory) uri else {
                        val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                        requireNotNull(DocumentsContract.createDocument(resolver, parent, part.mime(), part.getString("name")))
                    }
                    requireNotNull(resolver.openOutputStream(target, "wt")).use { it.write(bytes) }
                    count++
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            }
            ui.notice(when {
                count == 0 -> "Could not save file"
                parts.size == 1 -> "File saved"
                else -> "Saved $count of ${parts.size} files"
            })
        }
    }

    private fun open(part: JSONObject) {
        ui.lifecycleScope.launch {
            runCatching {
                val uri = withContext(Dispatchers.IO) {
                    val root = ui.cacheDir.resolve("view-attachments")
                    root.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }
                        ?.forEach { it.deleteRecursively() }
                    val dir = root.resolve(java.util.UUID.randomUUID().toString())
                    check(dir.mkdirs())
                    val target = dir.resolve(part.getString("name"))
                    check(target.canonicalFile.parentFile == dir.canonicalFile)
                    target.writeBytes(model.attachment(part))
                    FileProvider.getUriForFile(ui, ui.packageName + ".attachments", target)
                }
                ui.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, part.mime())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }.onFailure { if (it !is kotlinx.coroutines.CancellationException) ui.notice("Cannot open attachment") }
        }
    }

    // Adapted from the original reader's AttachmentListModalBottomSheet.
    fun show(page: JSONObject) {
        val parts = page.getJSONArray("files").objects()
        val appearance = NativeUiAppearance.Default
        val recipe = appearance.groupSurfaces.settingsGroup
        val body = recipe.create(ui).apply { recipe.bind(this, ui.palette) }
        val buttons = mutableListOf<NativeMaterialButtonView>()
        val sheet = MailSheet(ui).setTitle("Attachments").setView(body)
            .setOnDismissListener { buttons.forEach { it.close() } }
        val density = Density(ui)
        val fonts = createFontFamilyResolver(ui)
        fun act(action: () -> Unit) {
            if (!model.busy.value && model.page.value === page) {
                sheet.dismiss()
                action()
            }
        }
        for (part in parts) {
            val name = part.getString("name")
            val row = NativeSettingsRow(ui, ui.palette.settingsControls, NativeSettingsRowStyle(containerFill = true))
            row.bind(name, Formatter.formatFileSize(ui, part.getLong("size")), ui.getDrawable(R.drawable.ic_attachment)) {
                act { open(part) }
            }
            val button = NativeMaterialButtonView(ui, appearance.buttons.raisedIcon, density, fonts) { act { save(part) } }
            button.contentDescription = "Save $name"
            button.setLeadingIcon(ui.glyph(Glyph.Save))
            button.bind("", true, ui.palette.buttonPalette)
            buttons += button
            row.setAccessory(NativeButtonTouchTarget(button))
            body.addRow(row, NativeGroupLayout.LayoutParams(-1, -2))
        }
        if (parts.size > 1) sheet.setPositiveButton("Save all") { _, _ ->
            if (model.page.value === page) {
                model.downloads = parts
                folder.launch(null)
            }
        }
        sheet.show()
    }
}
