# Mining Fleet — Android widget for a mixed Bitcoin mining fleet

A home-screen **Android** widget and companion app to watch and control Bitcoin miners that don't
speak the same language: Antminer (Braiins OS, Vnish, stock cgminer), Bitaxe, NerdQAxe (AxeOS).
No account, no cloud, **no server required**. Kotlin, zero third-party dependency, MIT.

| Dashboard | Control (Braiins OS) | History | Alert thresholds |
|---|---|---|---|
| ![](fastlane/metadata/android/en-US/images/phoneScreenshots/1.jpg) | ![](fastlane/metadata/android/en-US/images/phoneScreenshots/2.jpg) | ![](fastlane/metadata/android/en-US/images/phoneScreenshots/3.jpg) | ![](fastlane/metadata/android/en-US/images/phoneScreenshots/4.jpg) |

## Install

1. Download the APK from [Releases](https://github.com/Silexperience210/mineurs-widget/releases/latest).
2. Open the app, tap **Scan**: the phone sweeps its local /24 (cgminer port 4028, AxeOS `/api/system/info`)
   in about 7 seconds and remembers what it finds.
3. Long-press the home screen → Widgets → Miners.

Later updates are offered inside the app (signed with the same key, checked against GitHub releases).

## Units are per firmware — this is the trap

| Firmware | Field | Unit | → TH/s |
|---|---|---|---|
| AxeOS (Bitaxe, NerdQAxe) | `hashRate` | GH/s | ÷ 10³ |
| Vnish | `GHS 5s` | GH/s | ÷ 10³ |
| Braiins OS | `MHS 5s` | MH/s | ÷ 10⁶ |

Best share shown is the **session** best (`bestSessionDiff`, cgminer `Best Share`), not the all-time record.

## What it does

- Per-machine tiles with filled sparklines, fleet charge bar, solo **lottery gauge** (expected time to a
  block from live network difficulty; best share as a fraction of difficulty).
- Plain-language diagnosis: `POOL DEAD · BACKUP OFF`, `HOT 78 °C`, `62 % OF EXPECTED`, `SILENT FOR 12 MIN`.
- A silent machine keeps its last values, greyed, with the age of the silence — never an ambiguous zero.
- Notifications (silent, hot, dead pool, collapsed hashrate, rejects) and **new best-share records**;
  adjustable thresholds.
- **Braiins OS**: port 4028 refuses every write (measured: `Invalid command`), so the app uses the
  Braiins REST API to restart mining and read the machine's error log. Credentials are tested against
  the machine before being saved, then AES-GCM encrypted with an Android Keystore key.
- **AxeOS** fine tuning (frequency, voltage, fan) within vendor limits — dry-run by default, automatic
  rollback if it overheats or hashrate drops below 70 % within 10 minutes, full write log, one-tap undo.
- Quick Settings tile with the fleet total.
- Optional dependency-free Python aggregator (`aggregator/`) for 7-day history (`/historique.json`).

Deliberately refused: firmware flashing, factory reset, any setting beyond vendor limits.

## Optional aggregator

```bash
cp aggregator/mineurs.config.exemple.json aggregator/mineurs.config.json   # your IPs, never committed
MINEURS_CONFIG=aggregator/mineurs.config.json python3 aggregator/mineurs_api.py   # :8792
```

Then enter `http://<host>:8792/miners.json` under *Source* in the app.

## Licence

MIT — see [LICENSE](LICENSE). The full French documentation is in [README.md](README.md).
