# GPS Photo Stamp (GPS फोटो स्टाम्प)

[हिन्दी](#-हिन्दी) | [English](#-english)

## 🇮🇳 हिन्दी

**GPS Photo Stamp** एक हल्का Android कैमरा और फोटो स्टाम्प ऐप है। यह फोटो पर नक्शा, पता, निर्देशांक, तारीख-समय और मौसम लगाता है, और यही जानकारी फोटो के EXIF डेटा में भी लिखता है। गैलरी की पुरानी फोटो पर भी यह सब जोड़ा या बदला जा सकता है।

### विशेषताएँ

- **लाइव GPS कैमरा**
  - स्क्रीन पर स्टाम्प ठीक वैसा ही दिखता है जैसा सेव होगा, फ़ोन आड़ा पकड़ने पर भी।
  - फ़्लैश (ऑटो / चालू / बंद), आगे-पीछे का कैमरा, और एक फोटो सेव होते-होते अगली खींचने की सुविधा।
  - फोटो स्क्रीन के बटन से खींचें या फ़ोन के volume बटन से।
  - जगह, समय और नोट तीनों अलग-अलग तय होते हैं। सिर्फ़ नोट लिखने से GPS या घड़ी नहीं रुकती।
  - 2 मिनट से पुरानी GPS लोकेशन फोटो पर कभी नहीं लगती।
- **फोटो इम्पोर्ट और एडिट**
  - फोटो का मौजूदा EXIF पढ़ता है और बताता है कि GPS और समय हैं या नहीं।
  - जगह चुनने के तरीके: वर्तमान GPS, नाम से खोज, नक्शा, या `28.6139, 77.2090` जैसा जोड़ा चिपकाना।
  - मौसम उसी घंटे का आता है जब फोटो खींची गई थी, चाहे फोटो वर्षों पुरानी हो।
  - कैमरे का मॉडल, एक्सपोज़र जैसी मूल जानकारी नई फोटो में बनी रहती है।
- **नक्शा**: नक्शा, सड़क और सैटेलाइट; बिना किसी API key के।
- **गैलरी**: `Pictures/GPSPhotoStamp` की फोटो देखें, शेयर करें, हटाएँ या दोबारा एडिट करें।
- **स्टाम्प सेटिंग्स**: रंग, स्थिति, निर्देशांक और तारीख का रूप, क्या-क्या दिखे; सब लाइव नमूने के साथ।
- **हिन्दी / English** एक टैप में।
- **त्योहार वाले आइकन**: होली, दिवाली, ईद, क्रिसमस और नए साल पर, एक दिन पहले से, बिना इंटरनेट के।
- **समस्या की रिपोर्ट (log)**: किसी फ़ोन पर ऐप ठीक न चले तो सेटिंग्स से log भेजें, फ़ाइल में सेव करें या पढ़ें। ऐप अचानक बंद हो जाए तो अगली बार खुलने पर खुद पूछता है।

### निजता और सुरक्षा

- कोई विज्ञापन नहीं, कोई account नहीं, कोई ट्रैकिंग नहीं।
- लोकेशन सिर्फ़ नक्शा, मौसम और पता लाने के लिए इंटरनेट पर जाती है। मौसम के लिए उसे लगभग 1 किमी तक गोल कर दिया जाता है।
- ऐप आपकी सभी फोटो नहीं देख सकता, सिर्फ़ वही जो आप चुनते हैं और जो उसने खुद बनाई हैं।
- Log फ़ोन में ही रहता है और तभी बाहर जाता है जब आप उसे भेजें। उसमें फ़ोन का मॉडल, सेटिंग्स और कैमरा, GPS व सेव की जानकारी होती है; आपकी लोकेशन, पता, नोट या फोटो नहीं।
- ऐप के अंदर से अपडेट तभी इंस्टॉल होता है जब फ़ाइल का आकार और SHA-256 सही हो, वह यही ऐप हो, नया वर्ज़न हो और उसी signing key से बना हो।

| अनुमति | क्यों |
| --- | --- |
| कैमरा | फोटो खींचने के लिए |
| लोकेशन | फोटो पर GPS लगाने के लिए, सिर्फ़ ऐप खुला रहने पर |
| फोटो की लोकेशन (`ACCESS_MEDIA_LOCATION`) | चुनी हुई फोटो का GPS पढ़ने के लिए, वरना Android उसे छिपा देता है |
| स्टोरेज (सिर्फ़ Android 9 और पुराने) | फोटो सेव करने के लिए |
| ऐप इंस्टॉल करना | ऐप के अंदर से अपडेट के लिए |

### डाउनलोड

नवीनतम APK [GitHub Releases](https://github.com/Aurobindoji/gps-photo-stamp/releases) पर है। Android 7.0 या नया चाहिए।

### सोर्स से बिल्ड

JDK 17 और Android SDK 36 चाहिए। Gradle अलग से लगाने की ज़रूरत नहीं, wrapper साथ में है।

```sh
git clone https://github.com/Aurobindoji/gps-photo-stamp.git
cd gps-photo-stamp
```

`local.properties` में SDK का पाथ लिखें, जैसे `sdk.dir=C\:\\Path\\To\\Android\\Sdk`, फिर (Windows में `gradlew.bat`):

```sh
./gradlew testDebugUnitTest assembleDebug
```

APK यहाँ मिलेगी: `app/build/outputs/apk/debug/app-debug.apk`। रिलीज़ साइन करने का तरीका [gradle/signing.gradle.kts](gradle/signing.gradle.kts) में लिखा है (`./gradlew signRelease`)। साथ में बनने वाली `GPSPhotoStamp-mapping.txt` सँभालकर रखें: किसी के भेजे log के पंक्ति-नंबर उसी से सोर्स कोड से मिलते हैं।

---

## 🇬🇧 English

**GPS Photo Stamp** is a light Android camera and photo stamp app. It puts a map, address, coordinates, date, time and weather on photos and writes the same facts into their EXIF data. It can also add or change all of this on existing photos.

### Features

- **Live GPS camera**
  - The stamp on the screen is exactly what will be saved, also when the phone is held sideways.
  - Flash (auto / on / off), front and back camera, and the next photo can be taken while the last one is still being saved.
  - Take photos with the button on the screen or with the phone's volume buttons.
  - Place, time and note are set independently. Adding a note never stops GPS or the clock.
  - A GPS position older than 2 minutes is never put on a photo.
- **Import and edit**
  - Reads a photo's EXIF data and says whether it has a position and a time.
  - Set the place from the current GPS, by name, on the map, or by pasting a pair such as `28.6139, 77.2090`.
  - The weather is that of the hour the photo was taken, even years ago.
  - Camera model, exposure and similar details are kept in the new photo.
- **Map**: street, road and satellite views, without any API key.
- **Gallery**: view, share, delete or edit the photos in `Pictures/GPSPhotoStamp`.
- **Stamp settings**: colours, position, coordinate and date formats and contents, with a live sample.
- **Hindi / English** with one tap.
- **Festival icons** for Holi, Diwali, Eid, Christmas and New Year, from the day before, offline.
- **Problem log**: when the app does not work properly on a phone, send the log from the settings, save it as a file or read it. After a crash the app offers it by itself the next time it is opened.

### Privacy and security

- No ads, no account, no tracking.
- The location only goes online to fetch the map, the weather and the address. For the weather it is rounded to about 1 km.
- The app cannot see all your photos, only the ones you pick and the ones it made itself.
- The problem log stays on the phone until you send it. It holds the phone model, the settings and what the camera, GPS and saving did, but not your location, address, note or photos.
- An in-app update is only installed when its size and SHA-256 sum are right, it is this app, it is newer, and it comes from the same signer.

| Permission | Why |
| --- | --- |
| Camera | To take photos |
| Location | To put GPS on photos, only while the app is open |
| Location in photos (`ACCESS_MEDIA_LOCATION`) | To read the GPS data of a photo you pick, which Android hides otherwise |
| Storage (Android 9 and older only) | To save photos |
| Install apps | For updates from inside the app |

### Download

The latest APK is on [GitHub Releases](https://github.com/Aurobindoji/gps-photo-stamp/releases). It needs Android 7.0 or later.

### Build from source

You need JDK 17 and Android SDK 36. Gradle comes with the project.

```sh
git clone https://github.com/Aurobindoji/gps-photo-stamp.git
cd gps-photo-stamp
```

Put the SDK path into `local.properties`, for example `sdk.dir=/path/to/Android/Sdk`, then:

```sh
./gradlew testDebugUnitTest assembleDebug
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. The tests in `app/src/androidTest` need a phone or an emulator: `./gradlew connectedDebugAndroidTest`. How to sign a release is described in [gradle/signing.gradle.kts](gradle/signing.gradle.kts) (`./gradlew signRelease`). Keep the `GPSPhotoStamp-mapping.txt` it writes beside the APK: it translates the line numbers in a log that somebody sends back to those of the source code.

### How it is built

Kotlin with Android's own views, Camera2 and coroutines. There are only two libraries: `kotlinx-coroutines` and `androidx.exifinterface` (for reading EXIF data).

```text
app/src/main/java/com/gpsphotostamp/app/
├── core/       Rules without any Android code, all covered by JVM tests:
│               coordinates, Plus Codes, EXIF writing, GPS rules, stamp text,
│               weather requests, release checks, festival dates, problem log
├── data/       Location, addresses, weather, map tiles, photo storage, settings, updates,
│               the report with the problem log
├── camera/     Camera2 on a thread of its own
├── stamp/      Draws the stamp (for the preview and the saved photo alike) and saves photos
├── ui/         The screens
├── MainActivity.kt        The three tabs
├── FestivalIcon.kt        Launcher icons around festivals
└── ShareProvider.kt       Shares the app's own APK file and the problem log, and nothing else
```

### Credits

Maps © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors and © Esri. Weather by [Open-Meteo](https://open-meteo.com/) (CC BY 4.0). Interface icons are based on Google's Material icons (Apache 2.0).
