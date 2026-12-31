package fi.jommi.rivi

import android.content.SharedPreferences

/** The first owner launch adopts After Hours. Subsequent choices, including an
 * explicitly restored pre-After Hours layout, take precedence over the default. */
internal object HomeLayoutSelection {
    const val APPLIED="afterHoursApplied"
    const val PINS="deskPins"
    const val PANORAMA="deskPanorama"
    const val SPLIT="deskSplit"
    private const val KEY="layout"

    fun read(settings:SharedPreferences,settingsGeneration:Long,migrate:Boolean):HomeLayout {
        val values=settings.all
        val saved=HomeLayout.parse(values[KEY] as? String)
        if(!migrate || values[APPLIED]==true)return saved
        return SettingsBackupGuard.writeResult(saved,settingsGeneration) {
            val current=settings.all
            if(current[APPLIED]==true)HomeLayout.parse(current[KEY] as? String)
            else {
                select(settings.edit(),HomeLayout.DESK).apply()
                HomeLayout.DESK
            }
        }
    }

    /** Use the caller's existing guarded edit so the flag and choice commit together. */
    fun select(editor:SharedPreferences.Editor,choice:HomeLayout):SharedPreferences.Editor =
        editor.putString(KEY,choice.name).putBoolean(APPLIED,true)

    /** No writes here. Include the marker in the validated plan so normal restore
     * verification and rollback cover it in the same commit as the restored layout. */
    fun restored(values:Map<String,Any>):Map<String,Any> {
        val value=values[KEY] as? String ?: return values
        val choice=requireNotNull(HomeLayout.fromIntent(value)) { "Invalid Home layout" }
        return values + (KEY to choice.name) + (APPLIED to true)
    }
}
