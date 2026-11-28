# SplitCam – Comprehensive Engineering Deviations & Compliance Log

This document records the compliance status, technical architecture decisions, platform restrictions, and hardware verification requirements for SplitCam (`com.gireesh.camviewsplit`).

**Audit update (2026-11-29):** The fixes listed below are being implemented on branch `fix/critical-recording-export-lifecycle` in [PR #1](https://github.com/girish001/SplitCam/pull/1), based on master commit `0ecafaf11a67d6006253a27dc48f307c01aaadcc`. Do not treat a source change or a green CI build as proof of physical-device behavior. Current CI status must be checked on the pull request before merge.

---

## 1. Compliance & Architecture Summary

| Reference ID | Feature / Component | Status | Implementation / Technical Detail |
| :--- | :--- | :--- | :--- |
| **DEV-001** | Mode-Aware Source Routing & Session Resolution | **IMPLEMENTED – EXISTING TEST COVERAGE** | Single `effectiveConfig` and `effectiveBottomSource` routing path in `MainScreen.kt` and `CompositionSourceResolver.kt`. In `SOCIAL_VIEWER` mode, bottom source resolves to `VideoSource.None` for recording/export while preserving saved Composition Mode settings. Check the latest PR CI result for the current test count and outcome. |
| **DEV-002** | Camera Permission Non-Blocking Lifecycle | **IMPLEMENTED – DEVICE REGRESSION CHECK REQUIRED** | Full-screen permission gate removed. Non-camera features are designed to remain usable without camera permissions; viewport permission request cards prompt permission on demand. Recheck the complete non-camera flow on device. |
| **DEV-003** | CameraX Recording Lifecycle & Async Finalization | **IMPLEMENTED – CI AND DEVICE VERIFICATION REQUIRED** | `CameraCaptureManager` now tracks STARTING/active/finalizing sessions, blocks overlapping sessions and source rebinding, and defers camera unbinding/handle cleanup until all required CameraX `Finalize` callbacks arrive. The coordinator's exact-once callback guard remains in place. Exercise start/stop, release-during-STARTING, release-during-recording, and dual-stream finalize orders on physical hardware. |
| **DEV-004** | Preview & Export Transform Parity | **IMPLEMENTED – RENDERED-OUTPUT VERIFICATION REQUIRED** | Gallery preview and export now use the shared transform engine; pan is stored as normalized viewport-independent fractions. FIT/FILL scaling uses the shared transform path and tests cover portrait/landscape scaling and pan normalization. Compare actual preview and exported frames across FIT/FILL, zoom, pan, rotations, split ratios, and device sizes before marking fully verified. |
| **DEV-005** | Bottom Viewer Audio Isolation During Recording | **IMPLEMENTED – DEVICE VERIFICATION REQUIRED** | The separate bottom local-video viewer pauses/mutes during recording; its pre-recording volume and user playback intent are restored afterward. Main and popup social WebViews guard HTML media playback during recording and attempt to restore prior mute/play state afterward. Composition gallery sources continue playing because they are intentional composition inputs. Social sites may require the user to resume playback afterward. Physical speaker-to-microphone pickup still requires acoustic testing. |
| **DEV-006** | Media Import & Deletion Consent Lifecycle | **IMPORT FIX IMPLEMENTED – FULL FLOW VERIFICATION REQUIRED** | Import now uses a production canonical MIME-to-extension resolver. Known MIME types determine the extension; unsupported/ambiguous MIME types are rejected instead of being mislabeled as JPEG/MP4; filename extensions are used only when MIME is absent. Tests call the production resolver. Deletion consent and MediaStore behavior still need end-to-end device verification. |
| **DEV-007** | Export Concurrency & File Cleanup | **IMPLEMENTED – CI VERIFICATION REQUIRED** | Export reservation is guarded atomically with a session ID. Cancellation no longer clears the active state before Media3 reports a terminal callback; new exports remain blocked during finalization and a cancelled session cannot report success. Verify cancellation during preparation, active export, and completion races; verify output cleanup and public-gallery copy on device. |
| **DEV-008** | Embedded OAuth WebView Platform Restrictions | **NOT FIXED – EXPLAINED LIMITATION** | Google (YouTube) and Meta (Instagram/Facebook) block account password logins inside embedded WebViews for security. Tapping **Open in App / Browser** opens official platform apps or default browser securely. |
| **DEV-009** | Embedded Speaker-to-Microphone Physical Audio Pickup | **NOT FIXED – EXPLAINED LIMITATION** | Physical speaker sound can still be picked up by the phone microphone if speaker volume is high. SplitCam automatically pauses/mutes bottom playback during top camera recording for maximum audio isolation, and clearly communicates this in UI snackbars. |
| **DEV-010** | Concurrent Dual-Camera Hardware HAL Execution | **IMPLEMENTED – PHYSICAL DEVICE VERIFICATION REQUIRED** | Simultaneous front + rear camera streaming requires physical device HAL multi-camera hardware support and a supported concurrent camera pair. Verify on a physical handset; unit tests cannot prove Camera HAL behavior. |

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
- **What Was Attempted**: Implemented CameraX `ConcurrentCamera` binding logic, single-camera fallback, and unit tests; see the latest CI run for actual results.
- **Alternative Solution**: Single-camera devices automatically display an informative message and switch to Camera + Gallery composition mode.
- **Risk / Impact on Users**: Dual camera mode functions on supported multi-camera hardware (e.g., Pixel 6+, Samsung Galaxy S21+).
- **User Approval / Physical Device Required**: Physical multi-camera Android handset required for hardware HAL validation.
- **Next Action Needed**: Perform manual verification on a physical multi-camera Android handset when available.
