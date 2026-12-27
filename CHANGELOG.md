# बदलाव / Changes

## 2.0.0

पूरा ऐप नए सिरे से लिखा गया है। पुरानी सेटिंग्स और सेव की हुई फोटो बनी रहती हैं।
*The whole app was written anew. Settings and saved photos are kept.*

### नया / New

- कैमरा खुला हो तो फ़ोन के **volume बटन** (ऊपर या नीचे) से भी फोटो खिंचती है। बाकी स्क्रीनों पर वे आवाज़ ही बदलते हैं। *While the camera is open, the phone's volume buttons take a photo too. Everywhere else they change the volume.*
- सेटिंग्स में **समस्या की रिपोर्ट (log)**: उसे भेजा, फ़ाइल में सेव किया या पढ़ा जा सकता है, ताकि किसी भी फ़ोन की गड़बड़ी जाँची जा सके। उसमें फ़ोन का मॉडल, सेटिंग्स और कैमरा, GPS व सेव की जानकारी होती है; लोकेशन, पता, नोट या फोटो नहीं। ऐप अचानक बंद हो जाए तो अगली बार खुलने पर, कैमरा चालू होने से पहले, log भेजने को पूछता है। *A problem log in the settings that can be sent, saved as a file or read, so that problems on any phone can be looked into. It holds the phone model, the settings and what the camera, GPS and saving did, but no location, address, note or photo. After a crash the app offers it the next time it is opened, before the camera starts.*

### ठीक की गई कमियाँ / Fixed

| पहले / Before | अब / Now |
| --- | --- |
| कैमरे में सिर्फ़ नोट जोड़ने पर भी लोकेशन और समय वहीं जम जाते थे। *Adding only a note froze place and time.* | जगह, समय और नोट अलग-अलग हैं। *Each is set on its own.* |
| ऐप में लौटने पर पुरानी जगह की लोकेशन फोटो पर लग सकती थी। *An old position could be stamped after coming back to the app.* | 2 मिनट से पुरानी लोकेशन नहीं लगती। *Nothing older than 2 minutes is used.* |
| दूसरी फोटो इम्पोर्ट करने पर पिछली फोटो का मौसम लगा रहता था। *The weather of the previous photo stayed on the next one.* | हर नई फोटो पर फ़ॉर्म साफ़ होता है। *Every photo starts with a clean form.* |
| पुरानी फोटो पर "मौसम लाएँ" बटन कुछ नहीं करता था। *Fetching weather for older photos did nothing.* | उसी घंटे का असली मौसम आता है। *It brings the weather of that hour.* |
| टैब बदलने पर एडिट मिट जाते थे। *Edits were lost when switching tabs.* | सब बना रहता है, ऐप दोबारा खुलने पर भी। *They stay, even after a restart of the app.* |
| सेव बीच में टूटने पर (जैसे स्टोरेज भरने पर) अधूरी फ़ाइल फ़ोन में पड़ी रह जाती थी और वजह नहीं बताई जाती थी। *When saving broke off, for example with a full storage, an unfinished file stayed behind and no reason was given.* | अधूरी फ़ाइल हटती है और वजह बताई जाती है। *It is removed and the reason is shown.* |
| बड़ी फोटो पर स्टाम्प बहुत छोटा और प्रीव्यू से अलग बनता था; लंबा नोट कार्ड से बाहर निकल जाता था। *On large photos the stamp was tiny and unlike the preview; long notes ran off the card.* | प्रीव्यू और फोटो एक ही कोड से बनते हैं। *Preview and photo come from the same code.* |
| फ़ोन स्थिर रहने पर एक मिनट बाद "GPS कमज़ोर" दिख सकता था; ऐप खुला रहते लोकेशन चालू करने पर GPS शुरू नहीं होता था। *GPS could look weak on a phone at rest, and it did not start when location was switched on while the app was open.* | दोनों ठीक। *Both fixed.* |
| इंटरनेट न होने पर एक नकली नक्शा बनता था। *Without internet an invented street map was drawn.* | सादा ग्रिड दिखता है। *A plain grid is shown.* |
| हाथ से चुनी जगह भी EXIF में "GPS" लिखी जाती थी। *Places chosen by hand were recorded as "GPS".* | "MANUAL" लिखा जाता है। *They are recorded as "MANUAL".* |
| इम्पोर्ट की गई फोटो से कैमरे की जानकारी मिट जाती थी। *Camera details were lost from imported photos.* | बनी रहती है, साथ में समय क्षेत्र भी। *They are kept, with the time zone added.* |
| कैमरे की अनुमति दो बार मना करने पर "अनुमति दें" बटन बेकार हो जाता था। *The "Grant" button did nothing after two refusals.* | सेटिंग्स खुलती हैं। *It opens the settings.* |
| दूसरा ऐप कैमरा ले ले या कैमरा सेवा रुक जाए तो कैमरा अपने आप नहीं लौटता था। *The camera did not come back by itself after another app took it or the camera service stopped.* | ऐप खुद फिर कोशिश करता है। *The app recovers by itself.* |

### सुरक्षा / Security

- अपडेट की फ़ाइल का SHA-256, आकार, package, वर्ज़न और signature इंस्टॉल से पहले जाँचे जाते हैं; डाउनलोड सिर्फ़ GitHub से। *Updates are checked for SHA-256, size, package, version and signer before installing, and only come from GitHub.*
- ऐप के पास सभी फोटो देखने की अनुमति नहीं रहती। चुनी हुई फोटो का GPS पढ़ने के लिए Android एक बार "फोटो और वीडियो" की अनुमति पूछता है; ऐप पहले समझाता है कि उससे सिर्फ़ चुनी हुई फोटो मिलती हैं। *The app no longer has access to all photos. To read the GPS data of a photo you pick, Android asks once about "photos and videos"; the app explains first that it still only gets the photos you pick.*
- दूसरे ऐप अब इस ऐप के अंदरूनी हिस्सों को नहीं चला सकते; पूरा `Pictures` फ़ोल्डर साझा करने वाला रास्ता हटा दिया गया है। *Other apps can no longer trigger internal parts, and the file provider that covered the whole `Pictures` folder is gone.*
- रिलीज़ बिल्ड अब कभी debug key से साइन नहीं होता। *Release builds are never signed with the debug key.*

### तेज़ और हल्का / Faster and lighter

- 1.9 सेकंड का एनिमेशन हटा; splash उतनी ही देर दिखता है जितनी ऐप खुलने में लगती है। *The 1.9 second animation is gone; the splash lasts only as long as the start takes.*
- कैमरे का काम अलग थ्रेड पर; फोटो सेव होते समय अगली फोटो खींची जा सकती है। *Camera work runs on its own thread, and the next photo can be taken while one is being saved.*
- APK 7.7 MB से घटकर लगभग 0.3 MB की हो गई; ऐप में सिर्फ़ दो लाइब्रेरी हैं। *The APK shrank from 7.7 MB to about 0.3 MB; only two libraries are left.*
- GPS और कैमरा सिर्फ़ तब चलते हैं जब उनकी स्क्रीन खुली हो। *GPS and camera only run while their screen is open.*

### ध्यान दें / Please note

- सेल्फ़ी अब उल्टी (शीशे जैसी) सेव नहीं होती, ताकि बोर्ड पर लिखा पढ़ा जा सके। पुराना तरीका सेटिंग्स में है। *Selfies are no longer saved mirrored, so that signs can be read. The old way is a setting.*
- ऐप हटाकर दोबारा लगाने पर पुरानी स्टाम्प फोटो फ़ोन की गैलरी में रहती हैं, पर ऐप की अपनी गैलरी में नहीं दिखतीं, क्योंकि ऐप सभी फोटो की अनुमति नहीं माँगता। *After removing and reinstalling the app, older stamped photos stay in the phone's gallery but no longer show in the app's own.*
- फोटो के छोटे नक्शे पर अब © OpenStreetMap या © Esri लिखा रहता है, जो नक्शा देने वालों की शर्त है। *The small map on photos now carries the credit its providers require.*
