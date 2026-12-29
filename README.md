# Jarvis Mobile v2.0 — "Hey Jarvis" + Full Automation + Safety Gate

A native **Android (Kotlin + Jetpack Compose)** voice assistant that listens for **"Hey Jarvis"** (plus *"OK Jarvis"*, *"Sun Jarvis"*, *"Arey Jarvis"*), understands **English, Hindi, and Hinglish**, executes **40+ automated phone tasks**, supports **multi-step chained commands & routines**, and **hard-pauses for confirmation + Biometric (Fingerprint/Face/PIN)** before any sensitive task.

## Everything Packed Into v2.0

### Hands-Free Wake Word
- **Always-on `"Hey Jarvis"` Service** ([`WakeWordService.kt`](app/src/main/java/com/jarvis/mobile/service/WakeWordService.kt)):
  - **One-shot:** *"Hey Jarvis torch on karo"* → detects wake phrase, strips it, executes immediately.
  - **Two-step:** *"Hey Jarvis"* → plays chime, greets you, listens for your next command.
  - **TTS Echo Suppression** via [`JarvisEventBus.kt`](app/src/main/java/com/jarvis/mobile/core/JarvisEventBus.kt) so Jarvis never wakes itself.

### Auto-Execute Features (Safe Tasks)
- **Multi-Step Chained Commands:** *"Torch on karo aur 7 baje ka alarm lagao phir YouTube chalao"*
- **Voice Routines (Built-in + Custom):** *Good Morning*, *Night Mode*, *Study / Focus Mode*, *Driving Mode*, plus custom multi-step routines created in the **Routines** tab!
- **Notes & Personal Memory:** *"Note likho gym 6 baje"*, *"Mere notes padho"*, *"Remember my bike number is MH12AB1234"*, *"Mera naam Rahul hai"*
- **Device & Media Controls:** Torch on/off, Alarm, Timer, Volume/Mute, Brightness, Ringer (Silent/Vibrate/Normal), Media Play/Pause/Next/Previous, Wi-Fi/Bluetooth/DND Settings
- **Live Screen Automation (Accessibility):** Screen Reader (*"Screen padho"* with OTP masking), Screenshot, Lock Screen, Quick Settings, Split Screen, Scroll Up/Down, Back/Home/Recents, Click button by label, Type into focused field
- **Productivity & Diagnostics:** Inline Calculator (*"15% of 2400 kitna hai"*), Clipboard Read/Copy (OTP masked), Calendar Event draft, Email draft, Battery + Free Storage + Network status, Selfie/Camera
- **40+ Indian & Global Apps:** WhatsApp, YouTube, YouTube Music, Instagram, Spotify, Netflix, Hotstar, JioCinema, Swiggy, Zomato, Blinkit, Zepto, Amazon, Flipkart, Meesho, Myntra, Uber, Ola, Rapido, GPay, PhonePe, Paytm, CRED, Groww, Zerodha, Telegram, Gmail, Maps, Truecaller, DigiLocker, IRCTC & more
- **Dual AI Brain:** Works **offline with zero API key** (`OfflineHinglishBrain.kt`) + optional **Gemini Interactions API (`gemini-helium`)** with all 43 tool definitions (`GeminiBrainClient.kt`).

### Sensitive-Action Permission Gate (Always Asks!)
- **UPI / Payments** (GPay, PhonePe, Paytm, transfers)
- **Delete Photos / Files / Contacts / Clear All Notes**
- **Uninstall Apps**
- **Emergency SOS (112 / 100 / 108)** *(prevents accidental dialing)*
- **OTP / PIN / Password Sharing**
- **Factory Reset / Wipe**

## Build & Install
```bash
ANDROID_HOME=/opt/android-sdk gradle assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`
