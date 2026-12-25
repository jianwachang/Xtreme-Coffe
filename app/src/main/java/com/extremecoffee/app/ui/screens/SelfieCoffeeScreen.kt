@file:OptIn(com.google.accompanist.permissions.ExperimentalPermissionsApi::class)

package com.extremecoffee.app.ui.screens

import android.Manifest
import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import com.extremecoffee.app.ui.AdaptiveSplit
import com.extremecoffee.app.ui.ButtonText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.extremecoffee.app.R
import com.extremecoffee.app.data.CoffeeRepository
import com.extremecoffee.app.ui.CoffeeScaffold
import com.extremecoffee.app.ui.goFresh
import com.extremecoffee.app.data.topEarnedBadge
import com.extremecoffee.app.ui.SelfieShare
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import java.io.File

class SelfieShot : ViewModel() { var bitmap by mutableStateOf<Bitmap?>(null) }

@Composable
fun SelfieCoffeeScreen(nav: NavController, eventId: String) {
    val context = LocalContext.current
    val ctxBar = stringResource(R.string.sf_here)
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val event by CoffeeRepository.eventFlow(eventId).collectAsState(initial = null)

    val camPermission = rememberPermissionState(Manifest.permission.CAMERA)
    LaunchedEffect(Unit) { if (!camPermission.status.isGranted) camPermission.launchPermissionRequest() }

    val imageCapture = remember { ImageCapture.Builder().build() }
    // Lo scatto resta anche ruotando il telefono; si azzera uscendo dalla schermata.
    val shotHolder = viewModel { SelfieShot() }
    var captured by shotHolder::bitmap
    var badgeText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching {
            val s = CoffeeRepository.loadMyStats(context)
            badgeText = topEarnedBadge(s)?.let { "${it.emoji} ${context.getString(it.titleRes)}" }
        }
    }

    CoffeeScaffold(stringResource(R.string.sf_title), nav, "selfie/$eventId", maxWidth = Dp.Unspecified) { mod ->
        Box(mod.fillMaxSize()) {
            val shot = captured
            when {
                // ---------- REVIEW: foto pronta + condivisione ----------
                shot != null -> {
                    AdaptiveSplit(
                        Modifier.padding(16.dp),
                        bottom = {
                            Button(
                                onClick = {
                                    val ok = SelfieShare.shareInstagramStory(context, shot)
                                    if (!ok) {
                                        Toast.makeText(context,
                                            context.getString(R.string.sf_ig_notfound),
                                            Toast.LENGTH_SHORT).show()
                                        SelfieShare.shareSystem(context, shot)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) { ButtonText(stringResource(R.string.sf_ig_story)) }

                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { SelfieShare.shareSystem(context, shot) },
                                    modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                                ) { Text(stringResource(R.string.sf_share)) }
                                OutlinedButton(
                                    onClick = {
                                        val ok = SelfieShare.saveToGallery(context, shot)
                                        Toast.makeText(context,
                                            if (ok) context.getString(R.string.sf_saved) else context.getString(R.string.sf_save_fail),
                                            Toast.LENGTH_SHORT).show()
                                        // Punto 7: dopo il salvataggio riuscito torna alla home.
                                        if (ok) nav.goFresh("home")
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                                ) { Text(stringResource(R.string.sf_save)) }
                            }
                            Spacer(Modifier.height(6.dp))
                            TextButton(onClick = { captured = null }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                Text(stringResource(R.string.sf_retake))
                            }
                        }
                    ) { area ->
                        Image(
                            bitmap = shot.asImageBitmap(),
                            contentDescription = stringResource(R.string.sf_title),
                            modifier = area.clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.Fit
                        )
                    }
                }

                // ---------- CAPTURE: anteprima fotocamera + cornice ----------
                camPermission.status.isGranted -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val pv = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                runCatching {
                                    val provider = future.get()
                                    val preview = Preview.Builder().build()
                                        .also { it.setSurfaceProvider(pv.surfaceProvider) }
                                    provider.unbindAll()
                                    provider.bindToLifecycle(
                                        lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, imageCapture
                                    )
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            pv
                        }
                    )

                    // pulsante scatto + anteprima della cornice (banda + logo + testo) in basso
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val dir = File(context.cacheDir, "images").apply { mkdirs() }
                                val file = File(dir, "selfie_${System.currentTimeMillis()}.jpg")
                                val meta = ImageCapture.Metadata().apply { isReversedHorizontal = true }
                                val opts = ImageCapture.OutputFileOptions.Builder(file).setMetadata(meta).build()
                                // orientamento attuale (anche orizzontale capovolto)
                                imageCapture.targetRotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
                                imageCapture.takePicture(
                                    opts, ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(o: ImageCapture.OutputFileResults) {
                                            captured = SelfieShare.frameFromFile(context, file, event, badgeText)
                                        }
                                        override fun onError(e: ImageCaptureException) {
                                            Toast.makeText(context, context.getString(R.string.sf_capture_fail), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.heightIn(min = 64.dp)
                        ) { ButtonText(stringResource(R.string.sf_take)) }
                        Spacer(Modifier.height(20.dp))
                        Surface(
                            color = Color(0xCC141414),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(painterResource(R.drawable.ic_coffee_marker), null, Modifier.size(48.dp))
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("EXTREME COFFEE", color = Color.White, fontWeight = FontWeight.Black)
                                    Text("\u2615 ${event?.barName ?: ctxBar}",
                                        color = Color(0xFFE8772E), fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // ---------- permesso negato ----------
                else -> {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(stringResource(R.string.sf_cam_perm),
                            textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { camPermission.launchPermissionRequest() }) {
                            Text(stringResource(R.string.sf_cam_btn))
                        }
                    }
                }
            }
        }
    }
}
