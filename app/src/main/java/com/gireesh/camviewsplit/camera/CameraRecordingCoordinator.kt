package com.gireesh.camviewsplit.camera

import android.net.Uri

enum class StreamStatus {
    NOT_STARTED,
    STARTING,
    RECORDING,
    STOPPING,
    FINALIZED,
    FAILED
}

class CameraRecordingCoordinator {

    var primaryStatus = StreamStatus.NOT_STARTED
        private set

    var secondaryStatus = StreamStatus.NOT_STARTED
        private set

    var isCallbackDelivered = false
        private set

    var primaryResultUri: Uri? = null
    var secondaryResultUri: Uri? = null

    var isDualCameraSession = false
        private set

    fun prepareSession(isDualCamera: Boolean) {
        primaryStatus = StreamStatus.STARTING
        secondaryStatus = if (isDualCamera) StreamStatus.STARTING else StreamStatus.FINALIZED
        isDualCameraSession = isDualCamera
        isCallbackDelivered = false
        primaryResultUri = null
        secondaryResultUri = null
    }

    fun onPrimaryStartSuccess() {
        primaryStatus = StreamStatus.RECORDING
    }

    fun onPrimaryStartFailure() {
        primaryStatus = StreamStatus.FAILED
    }

    fun onSecondaryStartSuccess() {
        secondaryStatus = StreamStatus.RECORDING
    }

    fun onSecondaryStartFailure() {
        secondaryStatus = StreamStatus.FAILED
    }

    fun onPrimaryFinalized(uri: Uri?, hasError: Boolean) {
        primaryStatus = if (!hasError && uri != null) {
            primaryResultUri = uri
            StreamStatus.FINALIZED
        } else {
            StreamStatus.FAILED
        }
    }

    fun onSecondaryFinalized(uri: Uri?, hasError: Boolean) {
        secondaryStatus = if (!hasError && uri != null) {
            secondaryResultUri = uri
            StreamStatus.FINALIZED
        } else {
            StreamStatus.FAILED
        }
    }

    val isTerminated: Boolean
        get() {
            val isPrimaryDone = primaryStatus == StreamStatus.FINALIZED || primaryStatus == StreamStatus.FAILED
            val isSecondaryDone = !isDualCameraSession || secondaryStatus == StreamStatus.FINALIZED || secondaryStatus == StreamStatus.FAILED
            return isPrimaryDone && isSecondaryDone
        }

    val isSuccessful: Boolean
        get() {
            val primaryOk = primaryStatus == StreamStatus.FINALIZED && primaryResultUri != null
            val secondaryOk = !isDualCameraSession || (secondaryStatus == StreamStatus.FINALIZED && secondaryResultUri != null)
            return primaryOk && secondaryOk
        }

    fun markCallbackDelivered(): Boolean {
        if (isCallbackDelivered) return false
        isCallbackDelivered = true
        return true
    }
}
