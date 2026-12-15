# GPS Photo Stamp (GPS फोटो स्टाम्प)

[हिन्दी](#-हनद-hindi) | [English](#-english)

---

## 🇮🇳 हिन्दी (Hindi)

**GPS Photo Stamp** एक नेटिव Android (Kotlin + Jetpack Compose) कैमरा और फोटो स्टाम्प ऐप है जो फोटो खींचते समय लोकेशन, मैप थंबनेल, तारीख-समय (Timestamp) और मौसम का विवरण स्टाम्प करता है — साथ ही गैलरी से पुरानी या बिना GPS वाली किसी भी फोटो को इम्पोर्ट करके उस पर जियोलोकेशन व टाइमस्टाम्प जोड़ने या एडिट करने की सुविधा देता है।

### मुख्य विशेषताएँ
- **लाइव GPS कैमरा (`Camera2 API`)**:
  - फ्रंट/बैक कैमरा स्विच, फ्लैश (Auto / On / Off), और स्क्रीन पर लाइव GPS स्टाम्प प्रीव्यू (HUD)।
  - फोटो खींचने से पहले भी कस्टम लोकेशन या कस्टम तारीख-समय सेट किया जा सकता है।
- **गैलरी से इम्पोर्ट व एडिट (`इम्पोर्ट / एडिट` टैब)**:
  - फ़ोन की गैलरी से कोई भी फोटो इम्पोर्ट करें — ऐप मौजूद EXIF मेटाडेटा अपने-आप पढ़ लेता है और बताता है कि GPS/टाइमस्टाम्प है या नहीं।
  - **जियोलोकेशन एडिट**: वर्तमान GPS लें, शहर/जगह खोजें, इंटरैक्टिव मैप पर टैप/ड्रैग करके पिन सेट करें, या सीधे Latitude / Longitude / Altitude / Address टाइप करें।
  - **टाइमस्टाम्प एडिट**: Date Picker, Time Picker, और "अभी का समय" बटन से तारीख-समय बदलें।
- **नेटिव इंटरैक्टिव मैप पिकर (बिना किसी API Key के)**:
  - **Map** (OSM France डिटेल्ड स्ट्रीट मैप), **Road** (ArcGIS World Street Map), और **Satellite** (ArcGIS World Imagery) — तीनों व्यू बिना किसी वॉटरमार्क के।
  - ड्रैग/पैन, टैप-टू-पिन, `+`/`−` ज़ूम, और मैप के अंदर ही सर्च बॉक्स।
- **प्रोफ़ेशनल GPS स्टाम्प कार्ड**:
  - बाईं ओर असली मैप थंबनेल + गोल्डन-हेलो ब्लैक-एम्बर लोकेशन पिन।
  - दाईं ओर पूरा पता (ऑटो **Plus Code** सहित), `Lat` / `Long` (7 दशमलव तक), तारीख + समय + टाइमज़ोन (`+0530`), और **Wind (km/h)**, **Pressure (hPa)**, **Humidity (%)**, **Temperature (°C)** (Open-Meteo से ऑटो-फ़ेच + एडिटेबल)।
- **असली EXIF मेटाडेटा**:
  - सेव की गई हर JPEG फ़ाइल में मानक EXIF टैग्स (`GPSLatitude`, `GPSLongitude`, `GPSAltitude`, `GPSDateStamp`, `GPSTimeStamp`, `DateTimeOriginal`) लिखे जाते हैं।
- **इन-ऐप गैलरी और द्विभाषी UI**:
  - `Pictures/GPSPhotoStamp` में सेव हुई फोटो देखें, उनका EXIF विवरण जांचें, शेयर करें, हटाएं, या दोबारा एडिटर में खोलें।
  - टॉप बार से 1-टैप में **हिन्दी / English** भाषा बदलें।
- **त्योहार वाले icon:** होली, दिवाली, ईद, क्रिसमस और नए साल पर (एक दिन पहले और त्योहार के दिन) ऐप का icon अपने-आप त्योहार वाला हो जाता है, बिना internet के, फिर सामान्य हो जाता है।

### APK डाउनलोड करें
नवीनतम इंस्टॉल करने योग्य APK फ़ाइल [GitHub Releases](https://github.com/Aurobindoji/gps-photo-stamp/releases) पेज से डाउनलोड करें।

### सोर्स से बिल्ड कैसे करें
1. रिपॉज़िटरी क्लोन करें:
   ```bash
   git clone https://github.com/Aurobindoji/gps-photo-stamp.git
   cd gps-photo-stamp
   ```
2. प्रोजेक्ट रूट में `local.properties` फ़ाइल बनाएं और अपना Android SDK पाथ जोड़ें:
   ```properties
   sdk.dir=C\:\\Path\\To\\Android\\Sdk
   ```
3. JDK 17 या JDK 21 तथा Gradle 8.14+ से बिल्ड करें:
   ```bash
   gradle testDebugUnitTest assembleDebug
   ```
4. तैयार APK यहाँ मिलेगा: `app/build/outputs/apk/debug/app-debug.apk`

---

## 🇬🇧 English

**GPS Photo Stamp** is a native Android app built with **Kotlin** and **Jetpack Compose** that captures photos with an embedded map thumbnail, address, GPS coordinates, timestamp, and weather overlay — and lets you import any existing photo from your Gallery (including photos without location or timestamp) to add or edit geolocation, timestamp, weather details, and standard EXIF metadata.

### Key Features
- **Live GPS Camera (`Camera2 API`)**:
  - Front/back camera toggle, flash control (Auto / On / Off), and real-time GPS & timestamp HUD preview.
  - Supports overriding location or timestamp before capture, with 1-tap reset back to live GPS & clock.
- **Gallery Import & Metadata Editor**:
  - Pick any photo from your device Gallery; automatically detects existing EXIF GPS & `DateTimeOriginal` metadata (and alerts if missing).
  - **Edit Geolocation**: Use current GPS, search places/cities via `Geocoder`, pick interactively on the built-in map, or enter Latitude, Longitude, Altitude, Address, and custom notes manually.
  - **Edit Timestamp**: Native Date Picker, Time Picker, quick "Now" button, and selectable date/time formats.
- **Native Interactive Tile Map Picker (Zero API Key Required)**:
  - 100% native Jetpack Compose slippy map with smooth drag-to-pan, tap-to-pin, `+`/`−` zoom, and in-map place search.
  - Switch between **Map** (OSM France detailed streets), **Road** (ArcGIS World Street Map), and **Satellite** (ArcGIS World Imagery) — all watermark-free.
- **Rich Visual Stamp Overlay**:
  - Left side: Real stitched map thumbnail centered on the photo's coordinates with a golden-halo black-and-amber map pin.
  - Right side: Translucent dark card with full address (auto-generated **Plus Code**), 2-column `Lat` / `Long`, 3-column `Date  Time  Timezone`, and 2×2 **Wind**, **Pressure**, **Humidity**, **Temperature** metrics (auto-fetched via keyless Open-Meteo API and manually editable).
  - Configurable position (Top/Bottom), theme (Dark / Classic / Light), coordinate format (Decimal / DMS / Both), visual watermark toggle, and EXIF write toggle.
- **Standard EXIF GPS & DateTime Writing**:
  - Writes standard `ExifInterface` tags (`TAG_GPS_LATITUDE`, `TAG_GPS_LONGITUDE`, `TAG_GPS_ALTITUDE`, `TAG_GPS_DATESTAMP`, `TAG_GPS_TIMESTAMP`, `TAG_DATETIME_ORIGINAL`) into saved JPEGs in `Pictures/GPSPhotoStamp`.
- **In-App Gallery & Bilingual UI**:
  - Inspect EXIF details, share, delete, or re-open any saved photo in the editor.
  - Instant 1-tap **Hindi (हिन्दी) / English** UI toggle in the top bar.
- **Festival icons:** around Holi, Diwali, Eid, Christmas and New Year (the day before and the day itself) the launcher icon changes to a festival version by itself, offline, and goes back afterwards.

### Download APK
Download the latest prebuilt APK from the [GitHub Releases](https://github.com/Aurobindoji/gps-photo-stamp/releases) page.

### Tech Stack & Project Structure
- **Language & UI**: Kotlin 2.2, Jetpack Compose (Material 3), Coroutines
- **Android APIs**: Camera2 API, `LocationManager` + `Geocoder`, `android.media.ExifInterface`, `MediaStore`, `Canvas` / `StaticLayout`
- **External Free Services (No API Key Needed)**:
  - Map tiles: OSM France, ArcGIS World Street Map, ArcGIS World Imagery
  - Weather: Open-Meteo Forecast API

```text
app/src/main/java/com/gpsphotostamp/app/
├── MainActivity.kt                      # Navigation, permissions, Hindi/English switch
├── camera/Camera2Controller.kt          # Camera2 preview, flash, lens flip, capture
├── model/StampModels.kt                 # Data models & stamp configuration
├── ui/
│   ├── AppStrings.kt                    # Bilingual Hindi & English strings
│   ├── components/
│   │   ├── InteractiveMapPickerDialog.kt # Native Compose slippy tile map picker
│   │   ├── StampConfigDialog.kt         # Stamp style & field toggles
│   │   └── StampOverlayCard.kt          # Live Compose stamp preview card
│   └── screens/
│       ├── CameraCaptureScreen.kt       # Live GPS camera + override dialog
│       ├── PhotoEditorScreen.kt         # Gallery import, geo/time/weather editor
│       └── SavedGalleryScreen.kt        # Saved photos grid & EXIF inspector
└── util/
    ├── ExifMetadataManager.kt           # Read & write standard EXIF GPS/DateTime
    ├── GalleryRepository.kt             # MediaStore query, share, delete
    ├── GeoFormatUtils.kt                # DMS/decimal/EXIF formatting & validation
    ├── LocationTracker.kt               # GPS/Network/Fused tracking & geocoding
    ├── MapTileFetcher.kt                # Multi-provider tile fetcher & Web Mercator math
    ├── PhotoStampRenderer.kt            # High-res Canvas stamp rendering & saving
    ├── PlusCodeUtils.kt                 # Pure-Kotlin Open Location Code encoder
    └── WeatherFetcher.kt                # Keyless Open-Meteo weather client
```

### Build from Source
1. Clone the repository:
   ```bash
   git clone https://github.com/Aurobindoji/gps-photo-stamp.git
   cd gps-photo-stamp
   ```
2. Create `local.properties` in the project root with your Android SDK path:
   ```properties
   sdk.dir=/path/to/Android/Sdk
   ```
3. Run unit tests and assemble the debug APK (requires JDK 17+ and Android SDK 36):
   ```bash
   gradle testDebugUnitTest assembleDebug
   ```
4. Output APK path: `app/build/outputs/apk/debug/app-debug.apk`

### Permissions Used
- `CAMERA` — Live photo capture
- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` — GPS coordinates & reverse geocoding
- `ACCESS_MEDIA_LOCATION` — Preserving original EXIF GPS coordinates when importing photos on Android 10+
- `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE` — Browsing and importing gallery photos
- `INTERNET` / `ACCESS_NETWORK_STATE` — Loading map tiles, place search, and weather data
