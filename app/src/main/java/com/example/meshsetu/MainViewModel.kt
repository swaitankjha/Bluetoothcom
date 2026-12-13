package com.example.meshsetu

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.StateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val meshManager = MeshManager(application)
    
    val messages: StateFlow<List<MeshManager.MeshMessage>> = meshManager.messages
    val sosAlerts: StateFlow<List<MeshManager.MeshMessage>> = meshManager.sosAlerts
    val sosPopups: StateFlow<List<MeshManager.MeshMessage>> = meshManager.sosPopups
    val connectionStatus: StateFlow<Boolean> = meshManager.connectionStatus
    val connectedPeersCount: StateFlow<Int> = meshManager.connectedPeersCount
    val connectedPeersList: StateFlow<List<MeshManager.PeerInfo>> = meshManager.connectedPeersList
    
    fun startMeshNetwork() {
        meshManager.startMesh()
    }
    
    fun stopMeshNetwork() {
        meshManager.stopMesh()
    }
    
    fun sendMessage(text: String) {
        meshManager.sendMessage(text, isSos = false)
    }
    
    fun sendSos(text: String = "EMERGENCY! I NEED HELP!") {
        meshManager.sendMessage(text, isSos = true)
    }
    
    fun dismissSosAlert(msgId: String) {
        meshManager.dismissSosPopup(msgId)
    }
    
    fun deleteSosHistory(msgId: String) {
        meshManager.deleteSosHistory(msgId)
    }

    fun deleteChatMessage(msgId: String) {
        meshManager.deleteChatMessage(msgId)
    }
    
    override fun onCleared() {
        super.onCleared()
        stopMeshNetwork()
    }
}
