package com.example.meshsetu

import android.content.Context
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import android.os.Build

class MeshManager(private val context: Context) {
    private val connectionsClient = Nearby.getConnectionsClient(context)
    private val STRATEGY = Strategy.P2P_CLUSTER // Mesh topology
    private val SERVICE_ID = "com.example.meshsetu.SERVICE_ID"
    
    // Own unique endpoint identifier for logic
    private val myEndpointId = UUID.randomUUID().toString()
    // Presentable name for UI
    private val myEndpointName = "${Build.MODEL} (${(1000..9999).random()})"

    // Connected peers in the mesh: maps endpointId to endpointName
    private val connectedEndpoints = mutableMapOf<String, String>()

    // Track recently seen message IDs to prevent infinite loops in the mesh
    private val seenMessageIds = mutableSetOf<String>()

    // Flows for UI updates
    private val _messages = MutableStateFlow<List<MeshMessage>>(emptyList())
    val messages: StateFlow<List<MeshMessage>> = _messages.asStateFlow()
    
    private val _sosAlerts = MutableStateFlow<List<MeshMessage>>(emptyList())
    val sosAlerts: StateFlow<List<MeshMessage>> = _sosAlerts.asStateFlow()

    private val _sosPopups = MutableStateFlow<List<MeshMessage>>(emptyList())
    val sosPopups: StateFlow<List<MeshMessage>> = _sosPopups.asStateFlow()

    private val _connectionStatus = MutableStateFlow(false)
    val connectionStatus: StateFlow<Boolean> = _connectionStatus.asStateFlow()
    
    data class PeerInfo(val endpointId: String, val name: String)

    private val _connectedPeersList = MutableStateFlow<List<PeerInfo>>(emptyList())
    val connectedPeersList: StateFlow<List<PeerInfo>> = _connectedPeersList.asStateFlow()
    
    private val _connectedPeersCount = MutableStateFlow(0)
    val connectedPeersCount: StateFlow<Int> = _connectedPeersCount.asStateFlow()

    data class MeshMessage(
        val id: String,
        val text: String,
        val isSos: Boolean,
        val isMine: Boolean,
        val senderId: String
    )

    fun startMesh() {
        startAdvertising()
        startDiscovery()
    }

    fun stopMesh() {
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        connectionsClient.stopAllEndpoints()
        connectedEndpoints.clear()
        updateConnectionStatus()
    }

    private fun startAdvertising() {
        val options = AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        connectionsClient.startAdvertising(
            myEndpointName, SERVICE_ID, connectionLifecycleCallback, options
        ).addOnSuccessListener {
            Log.d(TAG, "Advertising started")
        }.addOnFailureListener {
            Log.e(TAG, "Advertising failed", it)
        }
    }

    private fun startDiscovery() {
        val options = DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        connectionsClient.startDiscovery(
            SERVICE_ID, endpointDiscoveryCallback, options
        ).addOnSuccessListener {
            Log.d(TAG, "Discovery started")
        }.addOnFailureListener {
            Log.e(TAG, "Discovery failed", it)
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val remoteName = info.endpointName
            Log.d(TAG, "Endpoint found: $endpointId ($remoteName).")
            
            // Lexicographical trick: prevents both devices from calling requestConnection 
            // simultaneously, which significantly reduces connection latency and Bluetooth radio collisions.
            if (myEndpointName > remoteName) {
                Log.d(TAG, "Initiating connection to $endpointId")
                connectionsClient.requestConnection(
                    myEndpointName, endpointId, connectionLifecycleCallback
                ).addOnFailureListener {
                    Log.e(TAG, "Request connection failed", it)
                }
            } else {
                Log.d(TAG, "Waiting for $endpointId to initiate connection")
            }
        }

        override fun onEndpointLost(endpointId: String) {
            Log.d(TAG, "Endpoint lost: $endpointId")
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            Log.d(TAG, "Connection initiated: $endpointId. Accepting...")
            // Track the peer's name
            connectedEndpoints[endpointId] = info.endpointName
            // Automatically accept connections
            connectionsClient.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    Log.d(TAG, "Connected to: $endpointId")
                    updateConnectionStatus()
                }
                ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> {
                    Log.e(TAG, "Connection rejected: $endpointId")
                }
                ConnectionsStatusCodes.STATUS_ERROR -> {
                    Log.e(TAG, "Connection error: $endpointId")
                }
                else -> {
                    Log.w(TAG, "Unknown connection result: ${result.status.statusCode}")
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            Log.d(TAG, "Disconnected from: $endpointId")
            connectedEndpoints.remove(endpointId)
            updateConnectionStatus()
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                val bytes = payload.asBytes()
                if (bytes != null) {
                    val messageString = String(bytes)
                    handleIncomingMessage(messageString, endpointId)
                }
            }
        }
        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    // Format: "MESSAGE_ID|IS_SOS|SENDER_ID|TEXT"
    fun sendMessage(text: String, isSos: Boolean = false) {
        val msgId = UUID.randomUUID().toString()
        val payloadStr = "$msgId|${if (isSos) "1" else "0"}|$myEndpointId|$text"
        
        seenMessageIds.add(msgId) // I saw my own message
        
        val newMsg = MeshMessage(msgId, text, isSos, true, myEndpointId)
        if (isSos) {
            _sosAlerts.value = _sosAlerts.value + newMsg
            _sosPopups.value = _sosPopups.value + newMsg
        } else {
            _messages.value = _messages.value + newMsg
        }

        broadcastPayload(payloadStr)
    }

    private fun handleIncomingMessage(payloadStr: String, fromEndpoint: String) {
        val parts = payloadStr.split("|", limit = 4)
        if (parts.size == 4) {
            val msgId = parts[0]
            val isSos = parts[1] == "1"
            val senderId = parts[2]
            val text = parts[3]

            if (seenMessageIds.contains(msgId)) {
                return // Already processed this message, drop it to prevent infinite loop
            }
            
            seenMessageIds.add(msgId)

            val newMsg = MeshMessage(msgId, text, isSos, false, senderId)
            
            if (isSos) {
                _sosAlerts.value = _sosAlerts.value + newMsg
                _sosPopups.value = _sosPopups.value + newMsg
            } else {
                _messages.value = _messages.value + newMsg
            }

            // Relay message to all other connected peers (MESH routing)
            forwardPayload(payloadStr, fromEndpoint)
        }
    }

    private fun broadcastPayload(payloadStr: String) {
        if (connectedEndpoints.isEmpty()) return
        val payload = Payload.fromBytes(payloadStr.toByteArray())
        connectionsClient.sendPayload(connectedEndpoints.keys.toList(), payload)
    }
    
    private fun forwardPayload(payloadStr: String, excludeEndpoint: String) {
        val targets = connectedEndpoints.keys.filter { it != excludeEndpoint }
        if (targets.isEmpty()) return
        
        Log.d(TAG, "Forwarding message to ${targets.size} other peers")
        val payload = Payload.fromBytes(payloadStr.toByteArray())
        connectionsClient.sendPayload(targets, payload)
    }

    private fun updateConnectionStatus() {
        _connectionStatus.value = connectedEndpoints.isNotEmpty()
        _connectedPeersCount.value = connectedEndpoints.size
        _connectedPeersList.value = connectedEndpoints.map { PeerInfo(it.key, it.value) }
    }

    fun dismissSosPopup(msgId: String) {
        _sosPopups.value = _sosPopups.value.filter { it.id != msgId }
    }

    fun deleteSosHistory(msgId: String) {
        _sosAlerts.value = _sosAlerts.value.filter { it.id != msgId }
    }

    fun deleteChatMessage(msgId: String) {
        _messages.value = _messages.value.filter { it.id != msgId }
    }

    companion object {
        private const val TAG = "MeshManager"
    }
}
