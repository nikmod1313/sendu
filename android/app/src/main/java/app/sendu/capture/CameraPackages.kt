package app.sendu.capture

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore

/** Packages allowed to own captured media: a known list plus whatever handles camera intents on this device. */
object CameraPackages {
    private val KNOWN = setOf(
        "com.google.android.GoogleCamera",
        "com.sec.android.app.camera",
        "com.android.camera",
        "com.android.camera2",
        "com.oneplus.camera",
        "com.oplus.camera",
        "com.coloros.camera",
        "com.motorola.camera3",
        "com.motorola.cameraone",
        "com.huawei.camera",
        "com.hmdglobal.app.camera",
        "com.asus.camera",
        "com.sonyericsson.android.camera",
        "com.lge.camera",
        "com.vivo.camera",
        "com.bbk.camera",
        "com.transsion.camera",
        "com.nothing.camera",
        "com.realme.camera",
    )

    fun resolve(context: Context): Set<String> {
        val pm = context.packageManager
        val intents = listOf(
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA),
        )
        val resolved = intents.flatMap { pm.queryIntentActivities(it, PackageManager.MATCH_DEFAULT_ONLY) }
            .map { it.activityInfo.packageName }
        return KNOWN + resolved
    }
}
