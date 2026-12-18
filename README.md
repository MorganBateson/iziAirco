<p align="center"><img src="res/mipmap-xxxhdpi/iziairco_launcher.png" width="112" alt="iziAirco logo"></p>

# iziAirco — Smart M-Air alternative for Android | Mitsubishi Heavy Industries WF-RAC

[🇬🇧 English](README.md) · [🇳🇱 Nederlands](README.nl.md) · [🇩🇪 Deutsch](README.de.md) · [🇯🇵 日本語](README.ja.md)

> [!NOTE]
> **🚀 iziAirco is going cross-platform!**
>
> Looking for a Smart M-Air alternative for Windows or macOS? With iziAirco 0.6.0 we plan to migrate to Flutter and Dart, bringing local air conditioner control to Windows, macOS, iPhone and iPad alongside Android. Desktop system-tray and Mac menu-bar controls are planned. [Read the announcement and register your interest](https://github.com/MorganBateson/iziAirco/discussions/69). The new platforms are not available yet.

[![Download APK](https://img.shields.io/badge/Android-Download_APK-1769aa?logo=android&logoColor=white)](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk) [![Website](https://img.shields.io/badge/Website-iziAirco-174d91)](https://iziairco.app/) [![Donate](https://img.shields.io/badge/GoFundMe-Donate-16834b)](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB)

An independent native Android preview app for local control of Mitsubishi Heavy Industries air conditioners with compatible Smart M-Air (WF-RAC) Wi-Fi modules. No Home Assistant installation is required.

**[Download the latest Android APK](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk)**


**Latest stable release:** [0.5.1](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.1) · **Experimental release candidate:** [0.5.2 RC11](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11). Daikin support is in testing; compatibility with individual Wi-Fi adapters and models is not guaranteed. Mitsubishi Heavy Industries WF-RAC remains the primary supported platform.

**Next Android release:** 0.5.3 is in preparation and has not yet been published.

## Public roadmap

| | |
|---|---|
| Mitsubishi Heavy Industries — compatible WF-RAC | Available now |
| Android | Available now |
| TP-Link Tapo H100 / T310 | Available now |
| Android tablet | Tablet optimization in RC testing |
| iPhone / iPad | Planned |
| Windows / macOS | Planned |
| Daikin BRP069B4x — local Wi-Fi | [In testing](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11) |
| Gree | Under consideration — future testing |

[Public roadmap](https://iziairco.app/#roadmap) · [Register interest in future beta testing](mailto:hagipro@gmail.com?subject=iziAirco%20future%20beta%20testing) · [Knowledge Center](https://iziairco.app/knowledge/)


## Roadmap — desktop apps (planned)

Windows system-tray and macOS menu-bar integration are planned, with a compact live overview, quick controls and a resizable full control window. The planned 0.6.0 migration to Flutter and Dart will provide a shared cross-platform codebase, with native integration where needed. Local, cloud-free air conditioner control remains the goal. No release date has been set.

## Roadmap — Android tablet optimization (in testing)

Release candidates include adaptive tablet layouts, with a side-by-side unit list and control panel on wide screens. Further device, orientation and window-size compatibility testing is ongoing. The familiar branding and existing functionality remain the goal; stable delivery has not been announced.

## Roadmap — iPhone & iPad (planned)

iPhone and iPad support is part of the planned Flutter/Dart migration. We aim to retain core local WF-RAC controls, discovery, translations and diagnostics, subject to platform capabilities and real-device testing. Distribution and store approval requirements are still being evaluated. No release date has been set; beta testers are welcome.

## Features

- Local Wi-Fi control and device discovery, or manual IPv4 configuration.
- Power, operating modes, temperature, fan speed and airflow controls; availability depends on the module and firmware.
- Sensor readings where provided by the module, and Tapo connection diagnostics.
- English, Dutch, German and Japanese interface translations. Contributions welcome: [translation guide](TRANSLATING.md).
- Exportable connection logs and custom air conditioner names.

**Upgrade from 0.4.13 or earlier.** Version 0.5.0 starts a new signing identity. Android cannot install it over an older build signed with the previous key. Save any details you need before uninstalling. A fresh installation removes the app’s locally stored units, sensor links and settings.

## Getting started

1. Download and install `iziAirco.apk` on Android. Android may ask permission to install apps from the application used to open the file.
2. Connect your phone to the same Wi-Fi network as your air conditioner and open iziAirco. The list starts empty on a fresh installation.
3. Choose **Add air conditioner** and give the unit a name. Use **Search home Wi-Fi** to select a discovered module, or enter its local IPv4 address from your router.
4. Save to check the connection and add the unit. Repeat for each air conditioner you want to control. Scroll the home screen to see more units.
5. Open a card and choose **Manage air conditioner** to edit the name or address or remove that unit. Updates signed with the same certificate keep your paired units and their individual settings.

## Compatibility and local control

The app uses the local WF-RAC interface. Older modules may require a free local control slot for the first command. If a command is explicitly rejected, the app may register using the appropriate firmware protocol and retry once. Error details identify the step, response code and reported firmware. Sensor readings are displayed when the module provides them. The app sends commands only to private IPv4 addresses, remembers the first TLS certificate for HTTPS and supports HTTP for older modules. Availability and compatibility depend on your network, Wi-Fi module and firmware. This preview does not link a Google Home account.

## Version and source code

The version number identifies the installed build. See [GitHub Releases](https://github.com/MorganBateson/iziAirco/releases) for published versions and release notes.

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

The APK signature has been validated. Tests with a simulated module covered status, both command-frame versions, power on/off, three operating modes, all fan speeds, temperature limits and a rejected command. Compatibility is not guaranteed for every model.

## References & acknowledgements

A big thank you to the developers and contributors who have made local WF-RAC control possible through their open-source work:

- [jeatheak](https://github.com/jeatheak) — original pywfrac author, © 2022.
- [blues-sechseck](https://github.com/blues-sechseck) — pywfrac maintainer and WF-RAC research, © 2026. See [pywfrac](https://github.com/blues-sechseck/pywfrac) and [Mitsubishi-WF-RAC-Integration](https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration).
- [Anne Erdtsieck-Wijnen and Contributors](https://github.com/erdtsieck) — [AirLAN](https://github.com/erdtsieck/airlan), an independent local-control Android project and valuable implementation reference.

The [WF-RAC module reference](https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration/blob/main/docs/wf-rac-module-reference.md) documents the protocol. Temperature conversion tables are from pywfrac 0.1.21; applicable MIT notices are preserved in [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt). The referenced projects are independent of iziAirco.

## Supported Tapo accessories

iziAirco supports the [TP-Link Tapo H100 smart hub](https://www.tp-link.com/en/home-networking/smart-hub/tapo-h100/) and [Tapo T310 temperature and humidity sensor](https://www.tp-link.com/en/home-networking/smart-sensor/tapo-t310/) for local temperature readings through the hub. Other sensor models and automatic air-conditioner regulation from a Tapo sensor are not claimed as supported. Compatibility depends on hub firmware and authentication. See the [official Tapo website](https://www.tapo.com/) for product information.

## Support a good cause

If iziAirco is useful to you, consider visiting the [GoFundMe charity campaign](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB) to learn more or donate.

Developed by Morgan Bateson. Independent project, not affiliated with Mitsubishi Heavy Industries.
