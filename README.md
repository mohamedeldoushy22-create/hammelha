# حمّلها — Tanzeel

تطبيق أندرويد شخصي لتنزيل الفيديو والصوت من اللينكات، بواجهة عربية بالكامل، من غير حساب ولا سيرفر ولا تتبّع.

A personal Android app for downloading video and audio from links. Arabic-first interface, no account, no backend, no analytics.

---

## بالعربي

### التطبيق بيعمل إيه

- **الصق اللينك واختار الجودة**: بيدّي قايمة الجودات المتاحة للمقطع (SD → HD → FHD → الأصلية)، وبيوضّح لو الجودة دي (AV1/VP9) ممكن ما تشتغلش على التليفون، وبيقول لو الصوت لازم يتدمج مع الصورة.
- **متصفح جوه التطبيق**: بتفتح الصفحة اللي فيها الفيديو وتنزّله من غير ما تخرج من التطبيق. شريط العنوان بيفرّق بين اللينك والكلام: لو كتبت اسم موقع أو كلام عربي بيعمل بحث، ولو كتبت عنوان بيتفتح زي ما هو.
- **قائمة انتظار**: التنزيلات بتمشي واحدة ورا التانية، مع إيقاف مؤقت واستكمال وترتيب.
- **تحميل قائمة كاملة**: بتلزق لينك صفحة، والتطبيق بيجيب كل الفيديوهات اللي فيها وينزّل اللي تختاره.
- **قص المقطع**: بتنزّل جزء محدد من الفيديو بدل الملف كله. ولو الموقع رافض القص، بيقولك بصراحة ويقترح تنزيل الملف كامل.
- **سجل التحميلات**: كل تنزيل ووصفه وحالته، وفتح الملف من مكانه.
- **سطر ذكر في الرئيسية**: آية أو حديث قصير بخط النسخ المزخرف مع مصدره (القرآن، أو البخاري ومسلم بأرقام الأحاديث)، بيتغيّر كل مرة تفتح التطبيق، ومكتوب في الكود بسبع نصوص متحققة كبديل.
- **فلتر محتوى للكبار**: بحث آمن مفروض على كل بحث، وقايمة مواقع محجوبة مدمجة، ورفض لكلمات صريحة قبل ما أي طلب يطلع. كله شغّال افتراضيًا من غير مفتاح في الواجهة.

### إيه اللي مش موجود فيه عن قصد

مفيش تسجيل دخول ولا شاشة حساب، مفيش سيرفر ولا قاعدة بيانات، مفيش إحصائيات ولا تتبّع، ومفيش أي حاجة بتتبعت عن المستخدم. التطبيق بيشتغل على التليفون لوحده.

### التقنيات

- Kotlin، بدون Compose (واجهة Views مكتوبة بالكود).
- `compileSdk 34`، `minSdk 24`، `targetSdk 34`.
- [youtubedl-android](https://github.com/yausername/youtubedl-android) للتنزيل، وffmpeg للدمج والتحويل.
- الملفات: `app/src/main/kotlin/com/eldoushy/tanzeel/` — الشاشة `MainActivity.kt`، المحرّك `Engine.kt`، خدمة التنزيل `DownloadService.kt`، فلتر المتصفح `SafeWeb.kt`، الأذكار `Dhikr.kt`، الثيم `Theme.kt`.

### إزاي تبني

1. **المتطلبات**: JDK 17، وأندرويد SDK فيه `platforms;android-34` و`build-tools;34.0.0`.
2. **مسار الـ SDK**: اعمل ملف `local.properties` في جذر المشروع فيه:
   ```
   sdk.dir=/path/to/android-sdk
   ```
   (الملف ده مش موجود في الريبو، وبيتعمل محليًا.)
3. **البناء**:
   ```
   ./gradlew :app:assembleRelease
   ```
   الناتج في `app/build/outputs/apk/release/app-release.apk`.
4. **التوقيع** (اختياري): المشروع بيبني من غير توقيع. لو عندك مفتاح، اعمل `keystore.properties` في الجذر فيه `storeFile` و`storePassword` و`keyAlias` و`keyPassword`، والبناء هيوقّع لوحده. الملف ده **مش** في الريبو ومينفعش يتنشر.
5. **بعد البناء** (لو هتوقّع بإيدك):
   ```
   zipalign -f 4 app-release.apk aligned.apk
   apksigner sign --ks my.jks --min-sdk-version 24 --v1-signing-enabled true --v2-signing-enabled true --out app-signed.apk aligned.apk
   ```

### الترخيص والمكتبات الخارجية

- كود التطبيق ملك صاحبه. الريبو منشور للعرض بس، ومفيش ترخيص بيسمح بإعادة الاستخدام أو النشر أو التوزيع، ولا بالتعديل وإعادة التوزيع. التفاصيل في `LICENSE`.
- الخطوط (Aref Ruqaa، Baloo Bhaijaan 2، Cairo) بترخيص SIL Open Font License، ونصوصها في مجلد `licenses/`.
- قايمة المواقع المحجوبة من مشروع [StevenBlack/hosts](https://github.com/StevenBlack/hosts) بترخيص MIT، ونص الترخيص جوه التطبيق في `app/src/main/assets/block/LICENSE.txt`.

---

## English

### What the app does

- **Paste a link, pick a quality**: lists the available formats (SD → HD → FHD → original), warns when a codec (AV1/VP9) may not play on the phone, and says when sound has to be merged.
- **In-app browser**: open the page holding the video and download it without leaving the app. The address bar tells a search from an address: words or Arabic text become a search, a real address opens directly.
- **Queue**: downloads run one after another, with pause, resume and reordering.
- **Bulk download**: paste a page link and the app lists every video on it so you pick what you want.
- **Trim**: download a section of a video instead of the whole file. If a site refuses to cut, the app says so plainly and offers the full download.
- **History**: every download with its description and state, openable in place.
- **A dhikr line on the home screen**: a short Quran verse or hadith in a calligraphic face with its source (Quran, or Bukhari and Muslim with hadith numbers), rotating on each launch, with seven verified texts bundled as the offline fallback.
- **Adult-content filter**: SafeSearch forced on every search, a bundled blocklist of adult domains, and a word filter that refuses explicit terms before any request goes out. All on by default, with no switch in the UI.

### What it deliberately does not have

No login or account screen, no server or database, no analytics, no tracking, and nothing about the user leaves the phone.

### Stack

- Kotlin, plain Android Views (no Compose).
- `compileSdk 34`, `minSdk 24`, `targetSdk 34`.
- [youtubedl-android](https://github.com/yausername/youtubedl-android) for downloads, ffmpeg for merging and converting.
- Sources: `app/src/main/kotlin/com/eldoushy/tanzeel/` — `MainActivity.kt` (all screens), `Engine.kt` (extractor), `DownloadService.kt`, `SafeWeb.kt` (browser filter), `Dhikr.kt`, `Theme.kt`.

### Building

1. **Requirements**: JDK 17, Android SDK with `platforms;android-34` and `build-tools;34.0.0`.
2. **SDK path**: create `local.properties` in the project root with:
   ```
   sdk.dir=/path/to/android-sdk
   ```
3. **Build**:
   ```
   ./gradlew :app:assembleRelease
   ```
   Output: `app/build/outputs/apk/release/app-release.apk`.
4. **Signing** (optional): the project builds unsigned by default. To sign, add a `keystore.properties` in the root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. That file is not in the repository and must never be committed.
5. **Post-build** (if signing by hand):
   ```
   zipalign -f 4 app-release.apk aligned.apk
   apksigner sign --ks my.jks --min-sdk-version 24 --v1-signing-enabled true --v2-signing-enabled true --out app-signed.apk aligned.apk
   ```

### Licence and third-party work

- The app code belongs to its owner. This repository is published for viewing only; no licence is granted to reuse, redistribute, modify or republish it. See `LICENSE`.
- Fonts (Aref Ruqaa, Baloo Bhaijaan 2, Cairo) are under the SIL Open Font License; the licence texts are in `licenses/`.
- The blocklist comes from [StevenBlack/hosts](https://github.com/StevenBlack/hosts) under the MIT licence; its text ships inside the app at `app/src/main/assets/block/LICENSE.txt`.
