package app.sendu.tile

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import app.sendu.overlay.OverlayService
import app.sendu.ui.MainActivity

/**
 * Invisible step between the Quick Settings tile (or the app's button) and the camera: turns the Sendu handle on,
 * opens the phone's own camera, and closes itself. Starting the overlay service from here (a foreground
 * activity) is what Android 12+ requires.
 */
class LaunchCameraActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!OverlayService.canShow(this)) {
            // First run: the app explains and asks for "display over other apps".
            startActivity(Intent(this, MainActivity::class.java))
        } else {
            OverlayService.start(this, OverlayService.ACTION_SHOW)
            try {
                startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            } catch (_: ActivityNotFoundException) {
                startActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
            }
        }
        finish()
    }
}
