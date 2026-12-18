package org.scrib.transcriber

import android.content.Context
import org.opentranscribe.api.TranscriberCapabilities
import org.opentranscribe.api.TranscriptionModel
import java.io.File
import java.security.MessageDigest

internal fun transcriptionModel(
    id: String, name: String?, languages: List<String>?, detect: Boolean
) = TranscriptionModel().apply {
    this.id = id
    this.name = name
    supportedLanguages = languages?.distinct()?.takeIf { it.isNotEmpty() }?.toTypedArray()
    autoDetectLanguage = detect
}

// Only the service constructs these. An API id is never interpreted as a filesystem path.
class SelectedModel internal constructor(
    val model: TranscriptionModel,
    internal val file: ModelManager.ActiveModel? = null,
    internal val sherpaId: String? = null
)

internal class ModelInventory(val models: List<SelectedModel>, val defaultId: String?) {
    fun resolve(requested: String?): SelectedModel {
        val id = requested ?: defaultId ?: throw ModelNotAvailableException()
        return models.singleOrNull { it.model.id == id } ?: throw ModelNotAvailableException()
    }

    fun publish(caps: TranscriberCapabilities) {
        caps.models = models.map { it.model }.toTypedArray()
        caps.allSupportedLanguages = models.flatMap { it.model.supportedLanguages.orEmpty().asList() }
            .distinct().sorted().takeIf { it.isNotEmpty() }?.toTypedArray()
        val current = models.singleOrNull { it.model.id == defaultId }?.model
        caps.defaultModelId = current?.id
        caps.modelName = current?.name
        caps.modelReady = current != null || (defaultId == null && caps.modelReady)
        caps.supportedLanguages = current?.supportedLanguages
        caps.autoDetectLanguage = current?.autoDetectLanguage ?: false
    }

    companion object {
        fun installed(context: Context, readLanguages: Boolean): ModelInventory {
            val active = ModelManager.activeFileName(context)
            val sherpa = SherpaPlugins.plugin?.availableModels(context).orEmpty().map {
                SelectedModel(it, sherpaId = it.id.removePrefix("sherpa:"))
            }
            val selectedSherpa = sherpa.firstOrNull { it.sherpaId == active }
            var defaultId = selectedSherpa?.model?.id
            val models = mutableListOf<SelectedModel>()
            fun add(key: String, file: File, external: Boolean) {
                val entry = if (external) null else ModelCatalog.byFileName(key)
                val id = entry?.id ?: privateId(key)
                val tiny = TinyAsrAssets.isSelectedName(key)
                val metadata = when {
                    !readLanguages -> null
                    tiny -> ModelLanguages(TinyAsrAssets.languages, true)
                    else -> ModelLanguages.read(file)
                }
                val name = entry?.displayName ?: "Custom " + id.takeLast(8)
                val model = transcriptionModel(id, name, metadata?.codes, metadata?.detect ?: false)
                val path = file.absolutePath
                models.add(SelectedModel(model, ModelManager.ActiveModel(if (external) key else path, path)))
                if (selectedSherpa == null && active == key) defaultId = id
            }
            ModelManager.installedFileNames(context).forEach { add(it, ModelManager.fileFor(context, it), false) }
            ModelManager.externalModel(context)?.let { (name, path) ->
                val file = File(path)
                if (file.isFile && file.canRead()) add(ModelManager.EXTERNAL_PREFIX + name, file, true)
            }
            return ModelInventory(models + sherpa, defaultId)
        }

        private fun privateId(key: String): String = "custom:" + MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }
}
