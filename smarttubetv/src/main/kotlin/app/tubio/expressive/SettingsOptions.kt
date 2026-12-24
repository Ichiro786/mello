package app.tubio.expressive

import android.widget.Toast
import androidx.compose.runtime.*
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
import com.liskovsoft.smartyoutubetv2.common.misc.AppDataSourceManager

/** Keep presenter callbacks and the modal stack inside the current Settings profile. */
internal class SettingsOptions(
    private val activity: android.app.Activity,
    private val owns: () -> Boolean,
    private val allowed: () -> Boolean,
    private val searchable: Boolean = true,
) : AppDialogPresenter.Embedded {
    private val presenter = AppDialogPresenter.instance(activity)
    private class Page(val title: String, val groups: List<OptionCategory>, val id: Int,
                       val expand: Boolean, var focus: Int = 0, var radio: OptionItem? = null)

    private val stack = ArrayList<Page>()
    private var menu by mutableStateOf<MelloChoices?>(null)
    private var directory by mutableStateOf<MelloChoices?>(null)

    // One empty group (for example, no audio tracks yet) must not send the whole dialog to a second Activity.
    override fun accepts(categories: List<OptionCategory>) = allowed() &&
        categories.all { it.type in OptionCategory.TYPE_RADIO_LIST..OptionCategory.TYPE_STRING_LIST } &&
        categories.any { !it.options.isNullOrEmpty() }

    override fun show(categories: List<OptionCategory>, title: CharSequence?, expandable: Boolean,
                      transparent: Boolean, overlay: Boolean, id: Int) {
        directory = null
        val filled = categories.filter { !it.options.isNullOrEmpty() }
        val single = filled.singleOrNull()
        push(Page(title?.toString() ?: single?.title?.toString() ?: "Settings", filled, id,
            expandable && single != null))
    }

    private val overrides = mutableStateMapOf<String, Boolean>()
    fun preview(key: String): Boolean = overrides[key] ?: activity.previewPreferences().getBoolean(key, true)

    fun togglePreview(key: String) {
        if (!allowed()) return
        val value = !preview(key)
        activity.previewPreferences().edit().putBoolean(key, value).apply()
        overrides[key] = value
    }

    fun openDirectory() {
        val links = AppDataSourceManager.instance().getSettingItems(activity)
        val previewRows = listOf("enabled" to "Home previews", "sound" to "Preview sound").map { (key, label) ->
            MelloChoice(label, "Playback · This TV", checked = preview(key), toggle = true) {
                togglePreview(key)
            }
        }
        directory = MelloChoices("All settings", "Choose a group to search its options.",
            previewRows + links.map { link -> MelloChoice(link.title) { link.onClick.run() } })
    }

    private fun push(page: Page) {
        if (page.expand && page.groups.single().type == OptionCategory.TYPE_RADIO_LIST) {
            page.radio = page.groups.single().options.firstOrNull { it.isSelected }
            page.focus = page.groups.single().options.indexOf(page.radio).coerceAtLeast(0)
        }
        stack.add(page)
        render(page)
    }

    private fun render(page: Page) {
        val rows = page.groups.flatMap { group ->
            val type = group.type
            val title = group.title?.toString().orEmpty()
            if (!page.expand && type != OptionCategory.TYPE_SINGLE_BUTTON && type != OptionCategory.TYPE_SINGLE_SWITCH) {
                listOf(MelloChoice(title.ifBlank { page.title }, group.options.firstOrNull { it.isSelected }?.title?.toString().orEmpty()) {
                    push(Page(title, listOf(group), page.id, true))
                })
            } else group.options.map { item ->
                val toggle = type == OptionCategory.TYPE_CHECKBOX_LIST || type == OptionCategory.TYPE_SINGLE_SWITCH
                val radio = type == OptionCategory.TYPE_RADIO_LIST
                val checked = when {
                    toggle -> item.isSelected
                    radio -> page.radio === item
                    else -> null
                }
                MelloChoice(item.title?.toString().orEmpty(), item.description?.toString().orEmpty(), checked, toggle) {
                    val enable = !toggle || !item.isSelected
                    if (toggle && enable) {
                        item.required?.firstOrNull { !it.isSelected }?.let {
                            Toast.makeText(activity, "Also enable ${it.title}", Toast.LENGTH_LONG).show()
                        }
                        item.radio?.forEach { it.onSelect(false) }
                    }
                    if (radio) page.radio = item
                    item.onSelect(enable)
                }
            }
        }
        menu = MelloChoices(page.title, "Choose an option", rows, page.focus)
    }

    override fun isShown() = stack.isNotEmpty()
    override fun getViewId() = stack.lastOrNull()?.id ?: 0
    override fun isPaused() = !allowed()
    override fun isTransparent() = false
    override fun isOverlay() = false
    override fun canGoBack() = stack.size > 1
    override fun clearBackstack() {
        menu?.cancel()
        stack.clear()
        menu = null
    }
    override fun finish() {
        if (!isShown()) return
        clearBackstack()
        if (owns()) presenter.onFinish() else presenter.onViewDestroyed()
    }
    override fun goBack() {
        if (!canGoBack()) return finish()
        menu?.cancel()
        stack.removeAt(stack.lastIndex)
        render(stack.last())
    }

    @Composable
    fun Host() {
        DisposableEffect(this) {
            presenter.bind(this@SettingsOptions)
            onDispose {
                presenter.unbind(this@SettingsOptions)
                clearBackstack()
            }
        }
        val current = menu ?: directory ?: return
        val dismiss = {
            if (current === directory) directory = null else goBack()
        }
        MelloChoiceDialog(current, onBack = dismiss, searchable = searchable && current.rows.size >= 5) { index ->
            if (!allowed()) return@MelloChoiceDialog
            if (current === directory) {
                directory = null
                current.confirm(index, true)
            } else if (current === menu) {
                val page = stack.last()
                page.focus = index
                if (current.confirm(index, true) && current === menu) render(page)
            }
        }
    }
}
