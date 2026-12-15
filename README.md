# Disclaimer

This app is free, open-source software built with AI. Use it at your own risk. The developers are not liable for missed alarms.

# Your Alarm

A smart, powerful, and highly customizable alarm application for Android that adapts to your life, ensures you wake up, and integrates with your smart home.

## 🚀 Key Features

### 📅 Advanced Scheduling
*   **One-time, Recurring & Custom Cycles**: Set simple daily routines, specific dates, or create alarms that repeat on a cycle of 1 to 28 days—perfect for rotating shifts.
*   **Per-Day Customization**: Set different wake-up times for different days within a single alarm.
*   **Upcoming Events View**: A dedicated view to see all upcoming scheduled alarms. Modify or skip single occurrences with ease.

### 🏖️ Intelligent Holiday & Vacation Management
*   **Public & School Holiday Skipping**: Automatically skip alarms on public and school holidays. Supports hundreds of regions worldwide via [OpenHolidaysAPI](https://www.openholidaysapi.org) and [Nager.Date](https://nagerholidays.com/).
*   **Bridge Day Alerts**: Get a reminder the evening before if an alarm is set for a "bridge day" (a workday isolated between holidays and weekends), with a quick action to skip it.
*   **Scheduled Pauses**: Set a date range (like your vacation) to temporarily pause alarms without needing to remember to turn them back on later.

### 🧠 Waking Challenges
Stop the habit of "sleep-snoozing." Require a challenge to be completed before the alarm can be snoozed or dismissed:
*   **Math**: Solve arithmetic problems.
*   **Memory**: Recall a sequence of numbers.
*   **Typing**: Re-type specific phrases.
*   **Snooze Limits**: Configure challenges to trigger only after a certain number of snoozes, or set a maximum snooze count.

### 🖐️ Interactive Controls & UI
*   **Gestures**: Dismiss or snooze by shaking your phone or flipping it face down.
*   **UI Customization**: Personalize the alarm screen by adjusting the size, color, and position of the snooze and dismiss buttons.
*   **Material Design 3**: A clean interface with Light and Dark themes, featuring edge-to-edge layouts.

### 🎵 Personalized Audio & Haptics
*   **Flexible Sound Sources**: Use system ringtones, local audio files, entire folders, or streaming URLs.
*   **Gentle Wake-up**: Fade-in both sound and vibration over a customizable duration.
*   **Shuffle on Snooze**: Play a different sound from your selected folder every time you snooze.

### 🏠 Smart Home Integration
*   **Webhooks**: Automatically trigger your smart home (lights, coffee, heating) when your alarm rings, snoozes, or is dismissed. Supports GET, POST, and PUT methods with custom JSON payloads and Basic Auth.

### 📊 Utilities
*   **Home Screen Widgets**: Stay informed with widgets showing the next alarm or a live countdown.
*   **Backup & Restore**: Easily export your configuration and import it on a new device.
*   **System Logs**: Built-in log viewer for troubleshooting and transparency.

---

## 🛠️ Technical Stack
*   **Language**: [Kotlin](https://kotlinlang.org/)
*   **Database**: [Room](https://developer.android.com/training/data-storage/room) for persistent storage.
*   **Networking**: [Retrofit](https://square.github.io/retrofit/) & [OkHttp](https://square.github.io/okhttp/) for holiday APIs and webhooks.
*   **Background Tasks**: [WorkManager](https://developer.android.com/topic/libraries/architecture/workmanager) for reliable webhook delivery.
*   **UI Architecture**: ViewModel, LiveData, and ViewBinding.
*   **Requirements**: Android 14+ (API level 34 or higher).
*   **Exact alarms**: The app uses the automatically granted `USE_EXACT_ALARM` permission to schedule alarms reliably. Distribution through Google Play is subject to its exact-alarm permission policy.

---

## 🏗️ Development

### Prerequisites
*   Android Studio Ladybug (or newer)
*   JDK 21
*   Android SDK 34+

### Building
1.  Clone the repository:
    ```bash
    git clone https://github.com/yourusername/personal-alarm.git
    ```
2.  Open the project in Android Studio.
3.  Build the project using Gradle:
    ```bash
    ./gradlew assembleDebug
    ```

---

## 📄 License

This project is licensed under the terms specified in the [MIT License](https://mit-license.org/).

---

## ⭐ Support

If you find Task Tracker useful, please consider giving it a star on GitHub! It helps others discover the project.

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/M5G61ZZY8D)
