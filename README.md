This is an android app that can read [Digikam](https://www.digikam.org/)'s database. With this app you can view photos filtered by tags and\or albums which you have assigned using Digikam.

[Feature comparison](https://johnsamilin.github.io/?note=%D0%91%D0%BB%D0%BE%D0%B3%2FDigikam+Companion+aka+9x15%2FdigiKam+vs+9x15+Feature+Comparison.html)

## Name changed
Now it's called 9x15

## How to use it?
* Step 1. Place Digikam database in the folder where you store photos
* Step 2. Sync entire folder with your smartphone (ex. with Syncthing)
* Step 3. Install Digikam Companion, grant permission and voila!

## Build an APK

Run one of these commands from the repository root:

| Edition | Gradle command | Debug APK |
| --- | --- | --- |
| Standard — gallery, filters, and Sort Photos | `./gradlew :app:assembleStandardDebug` | `app/build/outputs/apk/standard/debug/app-standard-debug.apk` |
| Semantic — adds search by description and similar photos | `./gradlew :app:assembleSemanticDebug` | `app/build/outputs/apk/semantic/debug/app-semantic-debug.apk` |

For release builds, use `:app:assembleStandardRelease` or `:app:assembleSemanticRelease`. Both produce unsigned APKs unless release signing is configured.

Both editions use the same application ID. Install one over the other to keep app settings, provided both APKs use the same signing key and Android accepts the version. The standard edition does not bundle the model or ONNX Runtime. When switching back to the semantic edition, tap **Update index** to pick up changes and resume periodic indexing.

## Semantic photo search (`semantic` edition)

Open **Filter → Search → Update index** to index the synced photos on your device. Enter an English description such as `mountains at sunset` and tap **Show results** or go back to the gallery. Hatch marks on the **Tags**, **Albums**, and **Search** tabs show which filters are active. To search by example, open a photo, swipe up to show its details, and tap **Find similar photos**. Both searches use the active tag, album, and date filters and show up to 100 matches in similarity order. **Reset filter** clears all filters, including search; **Clear search** only clears the search.

The first index can take time. Android runs indexing in the background and periodically checks for changes after the first update. **Settings → Sort Photos** also queues an index update as soon as photos are added to digiKam. Use **Update index** to refresh sooner after a sync. Photos that are missing or cannot be decoded are skipped. The index is local to the device; it is not written into `digikam4.db` or synced.

The APK includes the quantized [TinyCLIP model](https://huggingface.co/wkcn/TinyCLIP-ViT-40M-32-Text-19M-LAION400M) under MIT. A first source build needs network access to fetch its pinned model files (about 87 MB); the installed app can index and search offline from the first run.

## How does it look like?
<img width="300" alt="Start screen" src="https://github.com/user-attachments/assets/a705212a-4d43-4d91-a022-50bb13b12bdb" />
<img width="300" alt="Searchable tags" src="https://github.com/user-attachments/assets/eef3d26f-7fca-4d1b-83bf-e3f7a9d7006f" />
<img width="300" alt="Detailed photo" src="https://github.com/user-attachments/assets/05cb9fd5-0641-4155-8d50-923246169643" />
<img width="300" alt="List" src="https://github.com/user-attachments/assets/ba082052-0b32-4976-8339-579e39baa790" />
<img width="300" alt="Settings" src="https://github.com/user-attachments/assets/91c777bd-4c9b-415c-a726-72e14c3e80d4" />
