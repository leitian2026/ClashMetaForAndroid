package com.github.kr328.clash.custom

import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.design.ProvidersDesign
import com.github.kr328.clash.design.R
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.pendingDir
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// CUSTOM (CUSTOM.md #46, not upstream): tapping a provider on the "external resources" page opens its file in the
// built-in editor. The same rights as in "browse files": only the files of a local-file profile can be written.
//
// Power: only a tap does anything. The list of paths is asked for once and kept until config.yaml changes.
class ProviderFileOpener private constructor(
    private val activity: android.app.Activity,
    private val scope: CoroutineScope,
) {
    private class Entry(val path: String, val format: String)

    private var cacheKey = ""
    private var cache: Map<String, Entry> = emptyMap()
    private var opening = false

    private fun open(provider: Provider) {
        if (opening) return

        opening = true

        scope.launch(Dispatchers.Main) {
            try {
                show(provider)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(activity.getString(R.string.provider_file_open_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                opening = false
            }
        }
    }

    private suspend fun show(provider: Provider) {
        if (provider.vehicleType == Provider.VehicleType.Inline) {
            return toast(activity.getString(R.string.provider_file_none))
        }

        val profile = withProfile { queryActive() } ?: return toast(activity.getString(R.string.provider_file_none))
        val id = profile.uuid.toString()
        val entry = entries(id)["${provider.type.name}:${provider.name}"]
            ?: return toast(activity.getString(R.string.provider_file_none))

        // the same folder "browse files" shows: the unsaved copy of the profile when there is one
        val file = withContext(Dispatchers.IO) {
            val pending = activity.pendingDir.resolve(id)
            val folder = if (pending.isDirectory) pending else activity.importedDir.resolve(id)

            folder.resolve("providers").resolve(entry.path).takeIf { it.isFile }
        } ?: return toast(activity.getString(R.string.provider_file_missing))

        val name = ProviderFileName.of(provider.name, file.name, entry.format)
            ?: return toast(activity.getString(R.string.provider_file_binary))

        activity.startActivity(
            EditorActivity.intent(
                activity,
                "$id/providers/${entry.path}",
                name,
                profile.uuid,
                readOnly = profile.type != Profile.Type.File,
            )
        )
    }

    private suspend fun entries(id: String): Map<String, Entry> {
        val dir = activity.importedDir.resolve(id)
        val key = withContext(Dispatchers.IO) {
            val config = dir.resolve("config.yaml")

            "$id:${config.lastModified()}:${config.length()}"
        }

        if (key == cacheKey) return cache

        val answer = withClash {
            queryCustomConnections(CustomConnections.SORT_PROVIDER_FILES, dir.absolutePath)
        }

        val result = withContext(Dispatchers.Default) {
            val json = JSONObject(answer)

            check(json.optBoolean("ok")) { json.optString("error") }

            val files = json.getJSONArray("files")

            (0 until files.length()).associate {
                val item = files.getJSONObject(it)

                "${item.getString("type")}:${item.getString("name")}" to
                    Entry(item.getString("path"), item.optString("format"))
            }
        }

        cache = result
        cacheKey = key

        return result
    }

    private fun toast(text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }

    companion object {
        /** Makes each row of the page's list open its file. [providers] is the list the page was built from. */
        fun attach(
            activity: android.app.Activity,
            scope: CoroutineScope,
            design: ProvidersDesign,
            providers: List<Provider>,
        ) {
            val list = design.root.findViewById<RecyclerView>(R.id.recycler_list) ?: return
            val opener = ProviderFileOpener(activity, scope)
            val ripple = TypedValue().also {
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
            }.resourceId

            fun bind(row: View) {
                if (row.hasOnClickListeners()) return // a row that comes back keeps its listener

                val background: Drawable? = ContextCompat.getDrawable(activity, ripple)

                row.background = background
                row.setOnClickListener {
                    providers.getOrNull(list.getChildAdapterPosition(it))?.let(opener::open)
                }
            }

            for (index in 0 until list.childCount) bind(list.getChildAt(index))

            list.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) = bind(view)

                override fun onChildViewDetachedFromWindow(view: View) = Unit
            })
        }
    }
}
