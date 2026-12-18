package app.simple.inure.zinure.ui

import android.content.Context
import androidx.core.os.ConfigurationCompat
import app.simple.inure.R
import app.simple.inure.models.DevelopmentPreferencesModel
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.zinure.guard.ZinureGuard
import java.text.Collator
import java.util.Locale

/**
 * Zinure: titles and descriptions of Preferences → Development from string
 * resources (Inure keeps them in English in [DevelopmentPreferences]), sorted
 * by the title shown. A toggle without an entry here keeps its English text.
 */
object ZinureDevStrings {

    private val texts: Map<String, Pair<Int, Int>> = mapOf(
            DevelopmentPreferences.IS_WEBVIEW_XML_VIEWER to (R.string.zinure_dev_webview_xml to R.string.zinure_dev_webview_xml_desc),
            DevelopmentPreferences.TEXTVIEW_DRAWABLE_INDICATOR to (R.string.zinure_dev_hide_indicators to R.string.zinure_dev_hide_indicators_desc),
            DevelopmentPreferences.MUSIC to (R.string.zinure_dev_music to R.string.zinure_dev_music_desc),
            DevelopmentPreferences.CRASH_HANDLER to (R.string.zinure_dev_crash_handler to R.string.zinure_dev_crash_handler_desc),
            DevelopmentPreferences.IMAGE_CACHING to (R.string.zinure_dev_image_caching to R.string.zinure_dev_image_caching_desc),
            DevelopmentPreferences.HOVER_ANIMATION to (R.string.zinure_dev_hover_animation to R.string.zinure_dev_hover_animation_desc),
            DevelopmentPreferences.CENTER_BOTTOM_MENU to (R.string.zinure_dev_center_bottom_menu to R.string.zinure_dev_center_bottom_menu_desc),
            DevelopmentPreferences.ALTERNATIVE_BATTERY_OPTIMIZATION_SWITCH to (R.string.zinure_dev_battery_switch to R.string.zinure_dev_battery_switch_desc),
            DevelopmentPreferences.LOAD_ALBUM_ART_FROM_FILE to (R.string.zinure_dev_album_art_file to R.string.zinure_dev_album_art_file_desc),
            DevelopmentPreferences.USE_OLD_STYLE_USAGE_STATS_PANEL to (R.string.zinure_dev_old_usage_stats to R.string.zinure_dev_old_usage_stats_desc),
            DevelopmentPreferences.ADD_BITMAP_TO_METADATA to (R.string.zinure_dev_bitmap_metadata to R.string.zinure_dev_bitmap_metadata_desc),
            DevelopmentPreferences.DISABLE_TRANSPARENT_STATUS to (R.string.zinure_dev_transparent_status to R.string.zinure_dev_transparent_status_desc),
            DevelopmentPreferences.LOAD_ALL_INSTALLER_PAGES to (R.string.zinure_dev_installer_pages to R.string.zinure_dev_installer_pages_desc),
            DevelopmentPreferences.IS_NOTCH_AREA_ENABLED to (R.string.zinure_dev_notch_area to R.string.zinure_dev_notch_area_desc),
            DevelopmentPreferences.IS_TEXT_SELECTABLE to (R.string.zinure_dev_text_selection to R.string.zinure_dev_text_selection_desc),
            DevelopmentPreferences.SHOW_GREETING_IN_TERMINAL to (R.string.zinure_dev_terminal_greeting to R.string.zinure_dev_terminal_greeting_desc),
            DevelopmentPreferences.OLD_STYLE_SCROLLING_BEHAVIOR_DIALOG to (R.string.zinure_dev_old_scrolling_dialogs to R.string.zinure_dev_old_scrolling_dialogs_desc),
            DevelopmentPreferences.USE_ALTERNATE_AUDIO_PLAYER_INTERFACE to (R.string.zinure_dev_alt_audio_player to R.string.zinure_dev_alt_audio_player_desc),
            DevelopmentPreferences.PADDING_LESS_POPUP_MENUS to (R.string.zinure_dev_popup_padding to R.string.zinure_dev_popup_padding_desc),
            DevelopmentPreferences.DIVIDER_ON_NAVIGATION_BAR to (R.string.zinure_dev_nav_divider to R.string.zinure_dev_nav_divider_desc),
            DevelopmentPreferences.PAUSE_IMAGE_LOADER to (R.string.zinure_dev_pause_image_loader to R.string.zinure_dev_pause_image_loader_desc),
            DevelopmentPreferences.EXPAND_HOME_HEADER to (R.string.zinure_dev_expand_home_header to R.string.zinure_dev_expand_home_header_desc),
            DevelopmentPreferences.USE_COLORFUL_HIGHLIGHT to (R.string.zinure_dev_colorful_highlight to R.string.zinure_dev_colorful_highlight_desc),
            DevelopmentPreferences.USE_PERISTYLE_INTERFACE to (R.string.zinure_dev_peristyle to R.string.zinure_dev_peristyle_desc),
            DevelopmentPreferences.USE_CORRESPONDING_COLOR_ON_HIGHLIGHT to (R.string.zinure_dev_corresponding_color to R.string.zinure_dev_corresponding_color_desc),
            DevelopmentPreferences.REFRESH_APPS_LIST_USING_LAUNCHER_SERVICE to (R.string.zinure_dev_launcher_refresh to R.string.zinure_dev_launcher_refresh_desc),
            DevelopmentPreferences.HIDE_CHIPS_CHECKED_ICON to (R.string.zinure_dev_chips_checked_icon to R.string.zinure_dev_chips_checked_icon_desc),
            ZinureGuard.DEVICE_ADMIN to (R.string.zinure_dev_device_admin to R.string.zinure_dev_device_admin_desc),
            ZinureGuard.KEEP_ADB_WIFI to (R.string.zinure_dev_keep_adb_wifi to R.string.zinure_dev_keep_adb_wifi_desc),
            ZinureGuard.KEEP_ACCESSIBILITY to (R.string.zinure_dev_keep_accessibility to R.string.zinure_dev_keep_accessibility_desc),
            ZinureGuard.FORCE_LANDSCAPE to (R.string.zinure_dev_force_landscape to R.string.zinure_dev_force_landscape_desc),
            DevelopmentPreferences.CLASSIC_HOME to (R.string.zinure_dev_classic_home to R.string.zinure_dev_classic_home_desc),
            DevelopmentPreferences.SHELF_HOME to (R.string.zinure_dev_shelf_home to R.string.zinure_dev_shelf_home_desc)
    )

    fun title(c: Context, m: DevelopmentPreferencesModel): String = texts[m.key]?.let { c.getString(it.first) } ?: m.title

    fun description(c: Context, m: DevelopmentPreferencesModel): String = texts[m.key]?.let { c.getString(it.second) } ?: m.description

    /** The toggles in the order of their shown titles (Turkish letters sorted as in Turkish). */
    fun sorted(c: Context, list: List<DevelopmentPreferencesModel>): List<DevelopmentPreferencesModel> {
        val collator = Collator.getInstance(ConfigurationCompat.getLocales(c.resources.configuration)[0] ?: Locale.getDefault())
        return list.sortedWith { a, b -> collator.compare(title(c, a), title(c, b)) }
    }
}
