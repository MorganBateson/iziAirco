<p align="center"><img src="res/mipmap-xxxhdpi/iziairco_launcher.png" width="112" alt="iziAirco logo"></p>

# iziAirco — Smart M-Air alternative for Android | Mitsubishi Heavy Industries WF-RAC

[🇬🇧 English](README.md) · [🇳🇱 Nederlands](README.nl.md) · [🇩🇪 Deutsch](README.de.md) · [🇯🇵 日本語](README.ja.md)

[![Download APK](https://img.shields.io/badge/Android-Download_APK-1769aa?logo=android&logoColor=white)](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk) [![Website](https://img.shields.io/badge/Website-iziAirco-174d91)](https://morganbateson.github.io/iziAirco/) [![Donate](https://img.shields.io/badge/GoFundMe-Donate-16834b)](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB)

An independent native Android preview app for local control of up to three Mitsubishi Heavy Industries air conditioners with compatible Smart M-Air (WF-RAC) Wi-Fi modules. No Home Assistant installation is required.

**[Download the latest Android APK](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk)** · Version 0.4.6

## Features

- Local Wi-Fi control and device discovery, or manual IPv4 configuration.
- Power, operating modes, temperature, fan speed and airflow controls; availability depends on the module and firmware.
- Sensor readings where provided by the module, and Tapo connection diagnostics.
- English, Dutch, German and Japanese interface translations. Contributions welcome: [translation guide](TRANSLATING.md).
- Exportable connection logs and configurable room names.

## Getting started

1. Download and install `iziAirco.apk` on Android. Android may ask permission to install apps from the application used to open the file.
2. Open iziAirco. The cards initially run in demo mode and do not control any physical air conditioner.
3. Connect your phone to your home Wi-Fi. Select the air conditioner pairing option and the Kitchen card (or another room). Search the home network or enter the local IPv4 address shown by your router. Discovered devices show their IP address and module ID. Room names can be changed.
4. Save and wait for the current status. Test a fan-speed change on one air conditioner before pairing the other two.

## Compatibility and local control

The app uses the local WF-RAC interface. Older modules may require a free local control slot for the first command. If a command is explicitly rejected, the app may register using the appropriate firmware protocol and retry once. Error details identify the step, response code and reported firmware. Sensor readings are displayed when the module provides them. The app sends commands only to private IPv4 addresses, remembers the first TLS certificate for HTTPS and supports HTTP for older modules. Availability and compatibility depend on your network, Wi-Fi module and firmware. This preview does not link a Google Home account.

## Version and source code

The version and release date appear at the bottom of the home screen according to the original documentation; tapping them opens the [repository](https://github.com/MorganBateson/iziAirco). Version 0.4.1 preserves forward slashes in Base64 commands in outgoing JSON. [AirLAN](https://github.com/erdtsieck/airlan#development) documents that WF-RAC modules may reject requests with escaped forward slashes.

## Connection logs

Select **Download connection log** at the bottom of an air conditioner's control screen. Android saves the text file in **Downloads**. The export contains the last 480 events for that card since version 0.3, including command values, status confirmations, HTTP and air conditioner codes, protocols and reported firmware versions. The documented export excludes IP addresses, MAC addresses, account IDs, credentials and raw network messages. Tapo entries record relevant connection steps and error codes. Settings allows clearing all connection logs or opening an email draft with a log attachment. The app does not send the file itself.

## Build from source

Requires a JDK, Android SDK Platform 35, Android SDK Build Tools 35.0.0, Bash and zip. Run from the repository root:

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export ANDROID_BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
./build.sh
```

The APK is written to `out/iziAirco.apk`. The script creates a local test signing key and random password, storing both in the ignored `out/` directory. For your own PKCS#12 key, set `AIRCO_SIGNING_KEY` and `AIRCO_KEY_PASSWORD`. Use the alias `airco`. The distributed APK's signing key is not included in this repository. A self-built APK signed with a different key requires a fresh installation.

## Testing

The APK signature has been validated. Tests with a simulated module covered status, both command-frame versions, power on/off, three operating modes, all fan speeds, temperature limits and a rejected command. The original test documentation notes that operation on the user's Pixel and connection to actual air conditioners still require verification. Compatibility is not guaranteed for every model.

## References

The protocol is documented in the [WF-RAC module reference](https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration/blob/main/docs/wf-rac-module-reference.md). Temperature conversion tables are from pywfrac 0.1.21; see [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt).

## Support a good cause

If iziAirco is useful to you, consider visiting the [GoFundMe charity campaign](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB) to learn more or donate.

Developed by Morgan Bateson. Independent project, not affiliated with Mitsubishi Heavy Industries.
