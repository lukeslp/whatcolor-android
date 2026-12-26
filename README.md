# What Color Is This?

I’m colorblind. When people find out, they point at something and ask me, “What color is this?” I made an app that answers the question.

Aim your camera at a shirt or tap a spot in a photo. The app gives you a color family, a description like “light muted blue,” and the closest match among 31,898 names. If you’re comparing two shirts, pin the first color and point the camera at the second. You can also save a swatch with a label you’ll recognize later.

Tap the hex code to copy the closest named color. Open Info to compare it with the exact color you sampled. On Android, Back closes Info first, then the result.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="215" alt="A point on a leaf identified as green">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="215" alt="Palette suggestions with named swatches and contrast pairs">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="215" alt="A practice number made of colored dots at the start of the screening">
</p>

## Try the color vision screening

Open **Settings → Color vision screening**. After a brightness check and a practice plate, you’ll see 14 plates with numbers or shapes. You can go back to Settings at any time. If your answers suggest a palette setting, tap **Use setting** to try it. You can change it later under **Color Vision Type**.

I adapted the plates from [Color Vision Plates](https://github.com/lukeslp/color-vision-plates). The screening is experimental. Its accuracy hasn’t been established, and it can’t diagnose or rule out a color vision condition. Lighting and display settings can affect what you see.

## What stays on your phone

This Android version works in airplane mode. It has no internet permission. The camera, photo picker, color names and screening all work locally. When you share the screening, the link contains no answers or results.

This app has its own storage. If you’ve saved colors in the web or Play version, choose **Saved → Export** there, then **Saved → Import** here. Keep the export if you plan to uninstall the old app.

## Build and test

Use JDK 21 and Android SDK 36. Set `ANDROID_HOME` to your SDK directory. Gradle downloads dependencies on the first build.

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The app runs on Android 7 or later with an up-to-date Android System WebView. Its package ID is `one.whatcoloristhis.offline`.

```sh
node --test tests/*.test.cjs
./gradlew lintRelease assembleRelease
```

The Node tests cover color differences, plate definitions, scoring, retakes, dialog navigation, camera permissions and color sharing. They use Node’s built-in test runner. The release build produces an unsigned APK in `app/build/outputs/apk/release/`.

The [Android activity](app/src/main/java/one/whatcoloristhis/offline/WhatColorActivity.java) serves the [picker and screening](app/src/main/assets/www/) from the APK. You can inspect both pages without a web build step.

[MIT license](LICENSE) and [Data and software credits](THIRD_PARTY_NOTICES.md)
