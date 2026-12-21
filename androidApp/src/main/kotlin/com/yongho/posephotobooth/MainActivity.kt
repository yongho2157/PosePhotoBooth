package com.yongho.posephotobooth

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yongho.posephotobooth.booth.BoothDeps

class MainActivity : ComponentActivity() {

    private lateinit var camera: AndroidCamera
    private var cameraBound = false
    private var granted by mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onPermissionsChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 부스 모드: 화면 꺼짐 방지, 전체 화면(가로 고정은 매니페스트에서).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        camera = AndroidCamera(applicationContext)
        val deps = BoothDeps(
            vision = camera,
            capturer = camera,
            decoder = AndroidPhotoDecoder,
            storage = AndroidStorage(applicationContext),
            timelapse = camera.timelapse,
        )

        onPermissionsChanged()
        if (!granted) permissionLauncher.launch(REQUIRED_PERMISSIONS)

        setContent {
            if (granted) {
                App(deps) { modifier -> AndroidCameraPreview(camera, modifier) }
            } else {
                PermissionScreen(
                    onRequest = { permissionLauncher.launch(REQUIRED_PERMISSIONS) },
                    onOpenSettings = ::openAppSettings,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        onPermissionsChanged()
    }

    private fun onPermissionsChanged() {
        granted = REQUIRED_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted && !cameraBound) {
            camera.bind(this)
            cameraBound = true
        }
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private companion object {
        /** Android 12부터는 근처 기기 권한, 11 이하는 BLE 스캔에 위치 권한이 필요하다. */
        val REQUIRED_PERMISSIONS: Array<String> = buildList {
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }.toTypedArray()
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color.Black),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("카메라와 근처 기기(블루투스) 권한이 필요해요", color = Color.White, fontSize = 28.sp)
        Text("카메라는 포즈 인식과 촬영에, 블루투스는 부스(ESP32) 연결에 써요.", color = Color.LightGray, fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onRequest) { Text("권한 허용") }
            OutlinedButton(onClick = onOpenSettings) { Text("설정 열기") }
        }
    }
}
