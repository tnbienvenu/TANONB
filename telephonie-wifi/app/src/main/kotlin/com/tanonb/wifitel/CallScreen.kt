package com.tanonb.wifitel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tanonb.wifitel.core.CallState
import com.tanonb.wifitel.core.LegStatus
import com.tanonb.wifitel.core.MAX_PARTICIPANTS
import com.tanonb.wifitel.core.Participant
import com.tanonb.wifitel.core.Target
import kotlinx.coroutines.delay

@Composable
fun CallScreen(
    phone: Phone,
    call: CallState,
    onAnswer: (video: Boolean) -> Unit,
    onCamera: () -> Unit,
    onCall: OnCall,
) {
    // Fond sombre pendant les appels, quel que soit le thème du téléphone.
    Box(Modifier.fillMaxSize().background(CallBrush)) {
        when (call) {
            is CallState.Incoming -> Incoming(phone, call, onAnswer)
            is CallState.InCall -> Talking(phone, call, onCamera, onCall)
            is CallState.Ended -> Centered {
                Person(call.peerName, call.reason)
                RoundAction(Icons.Rounded.Close, "Fermer", phone.calls::dismiss)
            }
            CallState.Idle -> Unit
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

/** Grand avatar entouré de halos, nom et état. */
@Composable
private fun Person(name: String, status: String, pulsing: Boolean = false) {
    val scale = if (pulsing) {
        rememberInfiniteTransition(label = "sonnerie").animateFloat(
            initialValue = 0.9f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "halo",
        ).value
    } else {
        1f
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            listOf(210.dp to 0.07f, 172.dp to 0.12f).forEach { (size, alpha) ->
                Box(
                    Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(CircleShape).background(Color.White.copy(alpha = alpha)),
                )
            }
            Avatar(name, 132.dp)
        }
        Spacer(Modifier.height(20.dp))
        Text(
            name, color = Color.White, style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
        Text(status, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Incoming(phone: Phone, call: CallState.Incoming, onAnswer: (Boolean) -> Unit) {
    val kind = if (call.video) "vidéo" else "audio"
    Centered {
        Person(call.peerName, if (call.conference) "Conférence $kind" else "Appel $kind entrant", pulsing = true)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundAction(Icons.Rounded.CallEnd, "Refuser", phone.calls::hangUp, color = Red, size = 72.dp)
            if (call.video) {
                RoundAction(Icons.Rounded.Call, "Audio seul", { onAnswer(false) }, size = 72.dp)
                RoundAction(Icons.Rounded.Videocam, "Décrocher", { onAnswer(true) }, color = Green, size = 72.dp)
            } else {
                RoundAction(Icons.Rounded.Call, "Décrocher", { onAnswer(false) }, color = Green, size = 72.dp)
            }
        }
    }
}

private fun status(participant: Participant) = when (participant.status) {
    LegStatus.CALLING -> "Appel en cours…"
    LegStatus.RINGING -> "Ça sonne…"
    LegStatus.CONNECTING -> "Connexion…"
    LegStatus.ACTIVE -> "En ligne"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Talking(phone: Phone, call: CallState.InCall, onCamera: () -> Unit, onCall: OnCall) {
    val frames by phone.calls.videoFrames.collectAsStateWithLifecycle()
    val camera by phone.cameraOn.collectAsStateWithLifecycle()
    val front by phone.frontCamera.collectAsStateWithLifecycle()
    val speaker by phone.speaker.collectAsStateWithLifecycle()
    var muted by remember { mutableStateOf(phone.calls.muted) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(call.startedAtMs) {
        while (call.startedAtMs != 0L) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }

    if (camera) CameraStream(phone, front) { preview = it }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
        val elapsed = ((now - call.startedAtMs) / 1000).coerceAtLeast(0)
        Surface(
            Modifier.align(Alignment.CenterHorizontally),
            color = Color.White.copy(alpha = 0.14f),
            contentColor = Color.White,
            shape = CircleShape,
        ) {
            Text(
                if (call.startedAtMs == 0L) "Appel…" else "%02d:%02d".format(elapsed / 60, elapsed % 60),
                Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(8.dp))
        // Une case par participant : son image, ou son avatar s'il est en audio.
        val columns = if (call.participants.size > 2) 2 else 1
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) {
                call.participants.chunked(columns).forEach { row ->
                    Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        row.forEach { participant ->
                            Tile(participant, frames[participant.key], Modifier.weight(1f).fillMaxSize())
                        }
                    }
                }
            }
            preview?.takeIf { camera }?.let {
                Image(
                    it.asImageBitmap(), "Votre image",
                    Modifier.align(Alignment.BottomEnd).padding(10.dp).size(96.dp, 128.dp)
                        // La caméra frontale s'affiche en miroir.
                        .graphicsLayer { scaleX = if (front) -1f else 1f }
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Toggle(if (muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, if (muted) "Micro coupé" else "Micro", muted) {
                muted = !muted
                phone.calls.muted = muted
            }
            Toggle(Icons.AutoMirrored.Rounded.VolumeUp, "Haut-parleur", speaker) { phone.speaker.value = !speaker }
            Toggle(if (camera) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff, "Caméra", camera, onCamera)
            if (camera) {
                Toggle(Icons.Rounded.Cameraswitch, "Retourner", false) { phone.frontCamera.value = !front }
            }
            if (call.participants.size < MAX_PARTICIPANTS) {
                Toggle(Icons.Rounded.PersonAdd, "Ajouter", false) { adding = true }
            }
            RoundAction(Icons.Rounded.CallEnd, "Raccrocher", phone.calls::hangUp, color = Red)
        }
    }

    if (adding) AddDialog(phone, call, onCall) { adding = false }
}

/** Bouton d'appel : blanc quand la fonction est activée. */
@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    RoundAction(
        icon, label, onClick,
        color = if (on) Color.White else Color.White.copy(alpha = 0.16f),
        iconColor = if (on) Night else Color.White,
    )
}

@Composable
private fun Tile(participant: Participant, frame: ByteArray?, modifier: Modifier) {
    val image = remember(frame) { frame?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    Surface(
        modifier,
        color = Color.White.copy(alpha = 0.08f),
        contentColor = Color.White,
        shape = RoundedCornerShape(24.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (image != null) {
                Image(image, participant.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Surface(
                    Modifier.align(Alignment.BottomStart).padding(10.dp),
                    color = Color.Black.copy(alpha = 0.55f),
                    contentColor = Color.White,
                    shape = CircleShape,
                ) { Text(participant.name, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
            } else {
                Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(participant.name, 88.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        participant.name, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                    Text(status(participant), color = Color.White.copy(alpha = 0.7f))
                }
            }
        }
    }
}

@Composable
private fun AddDialog(phone: Phone, call: CallState.InCall, onCall: OnCall, onClose: () -> Unit) {
    val peers by phone.discovery.peers.collectAsStateWithLifecycle()
    val absent = peers.filter { peer -> call.participants.none { it.id == peer.id } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ajouter à la conférence") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (absent.isEmpty()) Text("Aucun autre collègue connecté.")
                absent.forEach { peer ->
                    val name = peer.name.ifBlank { "Sans nom" }
                    ListItem(
                        headlineContent = { Text(name) },
                        leadingContent = { Avatar(name, 40.dp, online = true) },
                        modifier = Modifier.clickable {
                            onCall(listOf(Target(name, peer.host, peer.port, peer.id)), call.video)
                            onClose()
                        },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
    )
}
