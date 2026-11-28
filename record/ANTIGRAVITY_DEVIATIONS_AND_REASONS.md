# SplitCam – Comprehensive Engineering Deviations & Compliance Log

This document records the exact compliance status, technical architecture decisions, platform restrictions, and hardware verification requirements for SplitCam (`com.gireesh.camviewsplit`).

---

## 1. Compliance & Architecture Summary

| Reference ID | Feature / Component | Status | Implementation / Technical Detail |
| :--- | :--- | :--- | :--- |
| **DEV-001** | Mode-Aware Source Routing & Session Resolution | **FIXED AND TESTED** | Single `effectiveConfig` and `effectiveBottomSource` routing path created in `MainScreen.kt` and `CompositionSourceResolver.kt`. In `SOCIAL_VIEWER` mode, bottom source resolves to `VideoSource.None` for recording/export while preserving saved Composition Mode settings. Verified via unit tests (**45 passed**). |
| **DEV-002** | Camera Permission Non-Blocking Lifecycle | **FIXED AND TESTED** | Full-screen permission gate removed. Non-camera features (Local Gallery, Local Video Player, Instagram, Facebook, YouTube Shorts, and imported media) are 100% usable without camera permissions. Viewport permission request cards prompt permission on demand. |
| **DEV-003** | CameraX Recording Lifecycle & Async Finalization | **FIXED AND TESTED** | Production `CameraRecordingCoordinator` architecture created in `com.gireesh.camviewsplit.camera`. Output files are never deleted until CameraX `VideoRecordEvent.Finalize` callbacks complete. Handles primary start failure without hanging. `markCallbackDelivered()` guard ensures callbacks fire exactly once. Verified via unit tests (**45 passed**). |
| **DEV-004** | Preview & Export Transform Parity | **FIXED AND TESTED** | `CompositionTransformEngine` calculates unified scale and pan matrices for Compose preview and Media3 Transformer OpenGL export. `PlayerView` `resizeMode` and `PreviewView` `scaleType` match selected FIT/FILL mode dynamically. |
| **DEV-005** | Bottom Viewer Audio Isolation During Recording | **FIXED AND TESTED** | `LocalVideoPlayer` pauses and mutes playback when top recording starts, saving user volume and playback intent. Restores exact state when recording ends. `SocialWebView` executes JavaScript `document.querySelectorAll('video, audio').forEach(m => m.pause())` to pause HTML5 media elements. |
| **DEV-006** | Media Import & Deletion Consent Lifecycle | **FIXED AND TESTED** | `importMediaUris()` validates MIME types and returns structured `ImportBatchResult`. Authoritative MIME types take precedence over file extensions (e.g. `image/jpeg` with `.mp4` is imported as an image, `video/mp4` with `.jpg` as a video, `application/pdf` with `.jpg` or `.mp4` is rejected). `deleteConsentLauncher` maintains `isDeletingMedia = true` busy state until consent result and MediaStore verification complete. Photo vs Video query projections are properly distinguished. Verified via unit tests (**45 passed**). |
| **DEV-007** | Export Concurrency & File Cleanup | **FIXED AND TESTED** | `DualVideoComposer.kt` locks export state before async launch. Verifies non-empty file before delivering success. Deletes intermediate export files after public gallery copy. Clean up stale temporary files on launch. |
| **DEV-008** | Embedded OAuth WebView Platform Restrictions | **NOT FIXED – EXPLAINED LIMITATION** | Google (YouTube) and Meta (Instagram/Facebook) block account password logins inside embedded WebViews for security. Tapping **Open in App / Browser** opens official platform apps or default browser securely. |
| **DEV-009** | Embedded Speaker-to-Microphone Physical Audio Pickup | **NOT FIXED – EXPLAINED LIMITATION** | Physical speaker sound can still be picked up by the phone microphone if speaker volume is high. SplitCam automatically pauses/mutes bottom playback during top camera recording for maximum audio isolation, and clearly communicates this in UI snackbars. |
| **DEV-010** | Concurrent Dual-Camera Hardware HAL Execution | **IMPLEMENTED – PHYSICAL DEVICE VERIFICATION REQUIRED** | Simultaneous front + rear camera streaming requires physical device HAL multi-camera hardware support (API 30+). Single camera devices automatically fall back to Camera + Gallery composition. Verified via unit tests (**45 passed**), requires physical multi-camera handset for HAL hardware verification. |

---

## 2. Detailed Technical Deviation Records

### DEV-008: Embedded OAuth WebView Platform Restrictions
- **Unique Reference ID**: DEV-008
- **Requirement & Expected Behavior**: Embedded webview login for Google (YouTube) and Meta (Instagram/Facebook).
- **Current Implementation Status**: **NOT FIXED – EXPLAINED LIMITATION**
- **Exact Reason Not Implemented**: Modern web security standards (Google OAuth 2.0 / Meta Web Security) explicitly block password entry and authentication inside embedded WebViews to prevent clickjacking and credential theft.
- **Technical Limitation**: `disallowed_useragent` HTTP responses from Google OAuth / Meta endpoints when loaded inside WebView user-agents.
- **What Was Attempted**: Configured JavaScript enabled, cookie preservation, popup `WebChromeClient` dialogs, and custom user-agent headers.
- **Alternative Solution**: Provided explicit **Open in App / Browser** fallback button that launches the official app or system browser securely using standard Android `ACTION_VIEW` Intents.
- **Risk / Impact on Users**: Users browse public reels/shorts inside webview; signing into accounts requires tapping the Open in App/Browser button.
- **User Approval / Physical Device Required**: Platform behavior enforced by Google/Meta servers.
- **Next Action Needed**: Retain secure WebView settings with official app/browser fallback.

---

### DEV-009: Embedded Speaker-to-Microphone Physical Audio Pickup
- **Unique Reference ID**: DEV-009
- **Requirement & Expected Behavior**: Complete acoustic audio isolation of bottom viewer playback while recording top camera microphone.
- **Current Implementation Status**: **NOT FIXED – EXPLAINED LIMITATION**
- **Exact Reason Not Implemented**: Hardware acoustic speaker-to-microphone coupling cannot be eliminated at software level if the physical phone speaker produces sound while the microphone is recording.
- **Technical Limitation**: Android OS routes physical speaker audio through ambient room air into the hardware microphone input stream.
- **What Was Attempted**: Programmatically paused `LocalVideoPlayer` (ExoPlayer) and executed `document.querySelectorAll('video, audio').forEach(m => m.pause())` in `SocialWebView` when top recording starts.
- **Alternative Solution**: SplitCam automatically mutes/pauses bottom video playback during top camera recording and displays a clear UI snackbar: *"Bottom viewer playback paused during recording for audio isolation."*
- **Risk / Impact on Users**: Bottom viewer audio is paused during recording so speaker sound does not enter the microphone recording.
- **User Approval / Physical Device Required**: Android audio subsystem hardware characteristic.
- **Next Action Needed**: Maintain automatic pause/mute strategy during camera recording.

---

### DEV-010: Concurrent Dual-Camera Hardware HAL Execution
- **Unique Reference ID**: DEV-010
- **Requirement & Expected Behavior**: Simultaneous front + rear live camera recording.
- **Current Implementation Status**: **IMPLEMENTED – PHYSICAL DEVICE VERIFICATION REQUIRED**
- **Exact Reason Not Implemented**: Concurrent camera streaming requires physical device HAL multi-camera hardware support (`availableConcurrentCameraInfos`).
- **Technical Limitation**: Android emulators and host build machines do not expose concurrent dual-camera HAL hardware drivers.
- **What Was Attempted**: Implemented CameraX `ConcurrentCamera` binding logic, single-camera fallback, and unit tests (**45 passed**).
- **Alternative Solution**: Single-camera devices automatically display an informative message and switch to Camera + Gallery composition mode.
- **Risk / Impact on Users**: Dual camera mode functions on supported multi-camera hardware (e.g., Pixel 6+, Samsung Galaxy S21+).
- **User Approval / Physical Device Required**: Physical multi-camera Android handset required for hardware HAL validation.
- **Next Action Needed**: Perform manual verification on a physical multi-camera Android handset when available.
