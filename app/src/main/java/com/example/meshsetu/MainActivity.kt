package com.example.meshsetu

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.meshsetu.ui.theme.MeshsetuTheme

enum class Screen(val title: String, val icon: ImageVector) {
    CHAT("Chat", Icons.AutoMirrored.Filled.Chat),
    PEERS("Peers", Icons.Default.Group),
    SOS("Alerts", Icons.Default.Notifications),
    STATUS("Status", Icons.Default.Info)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val allGranted = permissions.entries.all { it.value }
            if (allGranted) {
                viewModel.startMeshNetwork()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        requestRequiredPermissions()

        setContent {
            MeshsetuTheme {
                var currentScreen by remember { mutableStateOf(Screen.CHAT) }
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = { TopBar(viewModel, currentScreen) },
                    bottomBar = { 
                        NavigationBar {
                            Screen.entries.forEach { screen ->
                                NavigationBarItem(
                                    icon = { Icon(screen.icon, contentDescription = screen.title) },
                                    label = { Text(screen.title) },
                                    selected = currentScreen == screen,
                                    onClick = { currentScreen = screen }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (currentScreen) {
                            Screen.CHAT -> ChatScreen(viewModel)
                            Screen.PEERS -> PeersScreen(viewModel)
                            Screen.SOS -> SosHistoryScreen(viewModel)
                            Screen.STATUS -> StatusScreen(viewModel)
                        }
                        SosAlertsOverlay(viewModel)
                    }
                }
            }
        }
    }

    private fun requestRequiredPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_STATE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            permissions.add(Manifest.permission.BLUETOOTH)
            permissions.add(Manifest.permission.BLUETOOTH_ADMIN)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }

        val missingPermissions = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missingPermissions.isNotEmpty()) {
            requestPermissionLauncher.launch(missingPermissions.toTypedArray())
        } else {
            viewModel.startMeshNetwork()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(viewModel: MainViewModel, currentScreen: Screen) {
    val connectionStatus by viewModel.connectionStatus.collectAsState()
    val connectedPeers by viewModel.connectedPeersCount.collectAsState()

    TopAppBar(
        title = { 
            Column {
                Text(currentScreen.title)
                Text(
                    text = if (connectionStatus) "Connected to $connectedPeers peers" else "Scanning...",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        },
        actions = {
            Button(
                onClick = { viewModel.sendSos() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Default.Warning, contentDescription = "SOS")
                Spacer(modifier = Modifier.width(4.dp))
                Text("SOS")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = if (connectionStatus) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
        )
    )
}

@Composable
fun ChatScreen(viewModel: MainViewModel) {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                // Consume the window insets so the list doesn't get pushed under the bottom bar unnecessarily,
                // but respects the IME (keyboard) insets.
                .imePadding() 
        ) {
            MessageList(viewModel)
        }
        MessageInput(viewModel)
    }
}

@Composable
fun PeersScreen(viewModel: MainViewModel) {
    val peers by viewModel.connectedPeersList.collectAsState()
    
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (peers.isEmpty()) {
            item {
                Text("No peers connected.", style = MaterialTheme.typography.bodyLarge)
            }
        }
        items(peers) { peerInfo ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Group, contentDescription = "Peer")
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(peerInfo.name, fontWeight = FontWeight.Bold)
                        Text("ID: ${peerInfo.endpointId}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun SosHistoryScreen(viewModel: MainViewModel) {
    val sosAlerts by viewModel.sosAlerts.collectAsState()
    var customSosText by remember { mutableStateOf("") }
    
    Column(modifier = Modifier.fillMaxSize()) {
        // Custom SOS Input
        Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Custom Emergency Broadcast", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = customSosText,
                    onValueChange = { customSosText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Describe the emergency...") }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = { 
                        if (customSosText.isNotBlank()) {
                            viewModel.sendSos(customSosText)
                            customSosText = ""
                        } else {
                            viewModel.sendSos()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Broadcast Custom SOS")
                }
            }
        }
        
        Text(
            text = "Emergency History", 
            fontWeight = FontWeight.Bold, 
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (sosAlerts.isEmpty()) {
                item {
                    Text("No SOS alerts.", style = MaterialTheme.typography.bodyLarge)
                }
            }
            items(sosAlerts) { alert ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = "SOS", tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "From: ${if (alert.isMine) "Me" else alert.senderId.take(4)}",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.deleteSosHistory(alert.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(alert.text, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
    }
}

@Composable
fun StatusScreen(viewModel: MainViewModel) {
    val connectionStatus by viewModel.connectionStatus.collectAsState()
    val connectedPeers by viewModel.connectedPeersCount.collectAsState()
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Network Status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Info, 
                        contentDescription = "Status",
                        tint = if (connectionStatus) Color.Green else Color.Gray
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (connectionStatus) "Online" else "Offline / Scanning")
                }
            }
        }
        
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Mesh Topology Stats", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Text("Direct Connections: $connectedPeers")
                Text(
                    "Network Type: P2P_CLUSTER (Mesh Routing enabled)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun MessageList(viewModel: MainViewModel) {
    val messages by viewModel.messages.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(messages) { message ->
            MessageBubble(message, onDelete = { viewModel.deleteChatMessage(message.id) })
        }
    }
}

@Composable
fun MessageBubble(message: MeshManager.MeshMessage, onDelete: () -> Unit) {
    val isMine = message.isMine
    val backgroundColor = if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
    val textColor = if (isMine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
    
    val alignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isMine) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.outline)
                }
            }
            Column(
                modifier = Modifier
                    .background(
                        color = if (message.isSos) MaterialTheme.colorScheme.errorContainer else backgroundColor,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(12.dp)
                    .widthIn(max = 220.dp)
            ) {
                if (!isMine) {
                    Text(
                        text = "User: ${message.senderId.take(4)}...",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (message.isSos) MaterialTheme.colorScheme.onErrorContainer else textColor.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = message.text,
                    color = if (message.isSos) MaterialTheme.colorScheme.onErrorContainer else textColor
                )
            }
            if (!isMine) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
fun MessageInput(viewModel: MainViewModel) {
    var text by remember { mutableStateOf("") }
    
    // Use WindowInsets.ime to add padding specifically for the keyboard
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.ime) 
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Type a message") },
                maxLines = 3 // Prevent it from getting too tall
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (text.isNotBlank()) {
                        viewModel.sendMessage(text)
                        text = ""
                    }
                },
                colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
fun SosAlertsOverlay(viewModel: MainViewModel) {
    val sosPopups by viewModel.sosPopups.collectAsState()
    
    if (sosPopups.isNotEmpty()) {
        val alert = sosPopups.first() // Show the oldest one first
        
        AlertDialog(
            onDismissRequest = { /* Force acknowledge button */ },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { 
                Text(
                    "EMERGENCY SOS", 
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                ) 
            },
            text = { 
                Column {
                    Text(if (alert.isMine) "You are broadcasting an emergency:" else "Received emergency broadcast from nearby user:")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = alert.text,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Sender ID: ${if (alert.isMine) "Me" else alert.senderId}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.dismissSosAlert(alert.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(if (alert.isMine) "Stop Broadcasting / Dismiss" else "Acknowledge")
                }
            }
        )
    }
}
