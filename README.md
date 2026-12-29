# משימות צוות – אפליקציית Android WebView סגורה

אפליקציית Android WebView עבור `https://david30102-ux.github.io/team-tasks/` עם חסימה קשיחה של כל אתר חיצוני.

## מה מותר ומה חסום
- **ניווט ראשי מותר:** רק `https://david30102-ux.github.io/team-tasks/` (ותצוגות `blob:`/`data:` פנימיות להדפסה ומסמכים).
- **בקשות רקע מותרות בלבד:**
  - `script.google.com` ו-`script.googleusercontent.com` (שרת הנתונים של האפליקציה)
  - `www.gstatic.com/firebasejs/` + שרתי Firebase (`firebaseinstallations.googleapis.com`, `fcmregistrations.googleapis.com`, `fcm.googleapis.com`, `team-tasks-6069.firebaseapp.com`)
- **חיוג (`tel:`):** פותח את החייגן של הטלפון.
- **חסום לגמרי:** כל אתר חיצוני אחר, חלונות קופצים ו-`target="_blank"`, כולל קישורי `wa.me` / WhatsApp.

## יכולות נתמכות
- שמירת חיבור ואחסון מקומי (Cookies / LocalStorage / IndexedDB)
- מיקרופון להקלטות קוליות
- בחירת קבצים להעלאה
- הורדת קבצי `blob:` / `data:` (PDF, Word, Excel, HTML) לתיקיית ההורדות
- הדפסה / שמירה כ-PDF
- תמיכה בתעודות אבטחה של משתמש (אתרוג / רימון / נטספרק) דרך `network_security_config.xml`

## בנייה ב-GitHub Actions (ללא בנייה לוקלית)
כל דחיפה לענף `main` בונה אוטומטית `app-release.apk` ומעלה אותו כ-Artifact בשם `team-tasks-apk` בלשונית **Actions**.
דחיפת תגית בגרסה `v*` יוצרת גם GitHub Release עם קובץ ה-APK מצורף.

## פרסום בחנות Aurora
הפרסום בנוי לפי `chanuta-dev/aurora-app-template`. פרטי האפליקציה בחנות נמצאים ב-`aurora-app.json`, והאייקון ב-`icon.png`.

לפני הפרסום הראשון:
1. מוסיפים ב-Settings ← Secrets and variables ← Actions את `RELEASE_KEYSTORE_BASE64` ואת `RELEASE_KEYSTORE_PASSWORD`.
2. הופכים את הריפו לציבורי, כי החנות מורידה את ה-APK בלי התחברות.

פרסום גרסה: `git tag v1.0.0 && git push origin v1.0.0`. התגית בונה, יוצרת Release ורושמת את האפליקציה בחנות.
