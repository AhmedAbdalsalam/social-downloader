# Social Downloader (Android)

تطبيق أندرويد بسيط بـ Kotlin و `youtubedl-android` (`yt-dlp` + `ffmpeg`) لتنزيل فيديوهات **فيسبوك، إنستجرام، وتيك توك** عبر مشاركة الرابط للتطبيق (Share Intent) مع اختيار الجودة (HD / SD) وتحديث تلقائي لـ `yt-dlp`.

## البناء والتحديث التلقائي عبر GitHub Actions

1. أنشئ مستودع جديد (Repo) على GitHub (مثلاً `social-downloader`)، ثم ارفع المشروع على فرع `main`:
   ```powershell
   git init -b main
   git add .
   git commit -m "Initial commit"
   git remote add origin https://github.com/USERNAME/REPO.git
   git push -u origin main
   ```
2. أي تعديل ترفعه بعدها على `main` هيشغّل `.github/workflows/build-apk.yml` تلقائيًا، ويبني APK جديد برقم إصدار `1.0.<run_number>` ويرفعه في **Releases**.
3. التطبيق نفسه هيشيك تلقائيًا على آخر إصدار في GitHub Releases عند الفتح، ولو فيه نسخة أحدث هيظهر لك تنبيه **"يتوفر تحديث جديد"** بضغطة واحدة لتنزيلها.

### تثبيت التحديث فوق النسخة القديمة بدون مسحها (موصى به)
أضف هذه الـ Secrets في **Settings → Secrets and variables → Actions** بمفتاح توقيع ثابت (`.jks`) حتى يظل التوقيع واحدًا في كل إصدار:
- `KEYSTORE_BASE64`: محتوى ملف `.jks` محوّل إلى Base64.
- `KEYSTORE_PASSWORD`: كلمة مرور الـ keystore.
- `KEY_ALIAS`: اسم الـ alias.
- `KEY_PASSWORD`: كلمة مرور الـ key.

بدون هذه الـ Secrets، الـ workflow سيبني `debug APK` تلقائيًا بدون فشل (لكن قد تحتاج حذف النسخة القديمة قبل التثبيت عند كل إصدار).

## البناء المحلي في Android Studio (اختياري)

1. افتح المجلد `D:\OpenCode\Gemeni\APK - Download` في Android Studio.
2. من القائمة: **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. مكان حفظ الفيديوهات على الموبايل: `Downloads/FBDownloader`.
