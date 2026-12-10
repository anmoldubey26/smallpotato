# 🥔 Small Potato (v2.0)

A chat-first, ADHD-friendly Android AI companion, memory vault, and accountability buddy built with Jetpack Compose, local SQLite, and multi-provider AI failover.

## What's New in v2.0
- **ChatGPT / Gemini-Style Free Chat + Full App Control:** Natural multi-turn conversation with live SSE streaming, switchable chat threads and modes (**Companion**, **Free Chat**, **Planning**, **Mental Check**, **Goggins Lockdown**), plus direct voice/chat control over timers, alarms, energy mode, personalities, and aggressive reminders.
- **6 Personalities Including David Goggins Mode:** Switch between **Warm Friend**, **Chill Potato**, **Gentle Coach**, **Playful Gremlin**, **David Goggins Mode** (strict, no-excuses accountability), and **Custom**.
- **Consequence-Based Motivation & Aggressive Reminders:** Optional consequence nudges ("what happens if you skip right now + one 2-minute step") and an **Aggressive Reminders** setting (**Off**, **Critical Only**, **All Active**) that keeps checking in with **Done ✓** / **Doing it now** lock-screen buttons until confirmed done.
- **Loud Ringing Alarms:** Dedicated alarm clock scheduler (`"ring an alarm in 10 minutes"` or `"set an alarm for 11:00 PM"`) with full-screen Snooze / Dismiss alerts.
- **Multi-Provider Free AI Failover:** Configure free keys across **Google Gemini**, **Groq** (`Llama 3.3 70B`, `GPT-OSS 120B/20B`, `Qwen 3.8 27B` Vision, `Whisper`), **OpenRouter (`:free`)**, and **Mistral**. If one model hits quota (`429`), Small Potato automatically switches to the next available model or provider.
- **Upgraded Voice Typing & Notebook OCR:** Record voice naturally (including pauses) via **Groq Whisper** (`whisper-large-v3-turbo`) with instant Android native speech fallback, or snap/pick a photo of handwritten notebook notes to extract tasks and memories via AI Vision.
- **Customizable Forgotten Idea Check-In:** Pick any **1–7 days** of the week, check-in time, item count, and source filter.
- **Adaptive Pattern Learning & JSON Backup:** Tracks peak focus hours and completions locally to adapt tone and timing, plus full **Export / Import Backup (`.json`)** in Settings.
- **Eco Token Saver & Usage Meter (v2.1):** Automatically turns off hidden Gemini thinking tokens (`thinkingLevel: "minimal"` / `thinkingBudget: 0`), filters context to relevant tasks & memories only, trims chat history to a strict token budget, cools down throttled (`429`) models, runs quick commands & background nudges locally for 0 tokens, and shows live daily token & call counts in Settings.
- **Release Optimization:** Paginated SQLite message loading, isolated chat composer state, R8 code/resource shrinking, and signed Release APK builds.

## Building the APK via GitHub Actions
Push this repository to GitHub (`main` branch), open the **Actions** tab, wait ~3–5 minutes for **Build Small Potato APK** to finish, and download **`small-potato-release-apk`** (`app-release.apk`) to install on your Android phone.
