package cn.elonzh.hanppie.ui.robot.remote

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.elonzh.hanppie.ui.app.activity
import cn.elonzh.hanppie.ui.design.LocalSystemBarDark

@Composable
internal actual fun RemoteOrientation(onBack: (() -> Unit)?) {
    val activity = LocalContext.current.activity()
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val darkBars by rememberUpdatedState(LocalSystemBarDark.current)
    val previous = rememberSaveable { activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    BackHandler(enabled = onBack != null) { onBack?.invoke() }
    DisposableEffect(activity, view, lifecycle) {
        fun enterImmersive() {
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        enterImmersive()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enterImmersive()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (activity?.isChangingConfigurations == false) {
                activity.requestedOrientation = previous
                activity.window?.let { window ->
                    WindowCompat.getInsetsController(window, view).apply {
                        show(WindowInsetsCompat.Type.systemBars())
                        isAppearanceLightStatusBars = !darkBars
                        isAppearanceLightNavigationBars = !darkBars
                    }
                }
            }
        }
    }
}
