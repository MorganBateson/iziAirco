# Android updates from GitHub

The GitHub-distributed app reads the official repository's stable [latest release endpoint][latest]. A 404 is treated as no release. The `downloads` branch remains available for manual downloads. To make a future stable update discoverable inside the app, publish a full GitHub Release tagged `vX.Y.Z` or `X.Y.Z` and attach exactly one `iziAirco-X.Y.Z.apk` or `iziAirco.apk`. Its manifest version name must match the tag, its version code must increase, and it must use the existing release signing certificate and application ID. GitHub's published date and release notes are used in the dialog. If GitHub supplies an asset digest, the app verifies it as well as file length and signing certificate.

The installer receives a read-only content URI for the verified APK in app-private cache. Android owns installation and confirmation. A successful update is recognized at startup and any pending APK is removed. Cancelled or failed downloads are deleted, and abandoned cache entries age out. Updates apply to the GitHub distribution. A future Google Play build needs a store-compatible update path and permission review.

References: [GitHub Releases][releases], [GitHub release assets][assets], [Android PackageManager][packages] and [Android installation intents][intent].

[latest]: https://api.github.com/repos/MorganBateson/iziAirco/releases/latest
[releases]: https://docs.github.com/en/rest/releases/releases
[assets]: https://docs.github.com/en/rest/releases/assets
[packages]: https://developer.android.com/reference/android/content/pm/PackageManager
[intent]: https://developer.android.com/reference/android/content/Intent#ACTION_INSTALL_PACKAGE
