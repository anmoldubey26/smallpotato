# 🥔 Small Potato (v3.0)

A chat-first, Kaizen-inspired ADHD Android friend, Brain Park organizer, and habit mirror built with Jetpack Compose, local SQLite, and multi-provider AI failover.

## What's New in v3.0
- **Brain Park (`0 tokens` Capture) + End-of-Day AI Organizer:** Quickly dump mid-task distractions (*while drawing or studying*) into your Brain Park Inbox with zero interruption. Organize anytime (or at night) in 1 single AI call—with a Settings toggle between **Auto-Apply Immediately** and **1-Tap Review Card**.
- **Floating Corner AI Bubble + Flexible Custom Shelves:** Talk to the `🥔✨` Bubble in **Life Hub** to dynamically create, rename, hide (**Quiet Shelves**), delete, or move items between custom shelves—or add 1-line AI sorting rules without touching Notion!
- **Predictive Keyboard-Style Suggestions & Temporary Sprints:** Tap Gboard-style chips in **Life Hub** for Daily Routines, time-bounded **Exam/Goal Sprints** (e.g., 3 subjects for 7 days that auto-expire), and **5-min Rescue Mini chips 🌱** when routines struggle.
- **Privacy-Strict Brain #2 (Behavioral Mirror):** Tracks peak focus, distraction, and snooze patterns privately (never reading or exporting personal chats/memories) and generates an exportable Pattern & Friction Report you can copy cleanly.
- **Game-Style Walkthrough Tutorial:** Interactive 6-quest guide introducing the v3.0 features, with a toggle to enable/disable or replay in Settings.
- **Eco Token Saver + Multi-Provider AI Failover:** Disables hidden Gemini thinking tokens (`thinkingLevel: "minimal"` / `thinkingBudget: 0`), filters prompt context, tracks daily token usage, and auto-switches across **Gemini**, **Groq** (`Whisper` voice + chat), **OpenRouter**, and **Mistral**.

## Building the APK via GitHub Actions
Push this repository to GitHub (`main` branch), open the **Actions** tab, wait ~3–5 minutes for **Build Small Potato APK** to finish, and download **`small-potato-release-apk`** (`app-release.apk`) to install on your Android phone.
