# GeoTag Studio v2 (Android)

Open-source, ad-free Android geotagging camera and full manual tag editor built with Kotlin, Jetpack Compose, CameraX, osmdroid, Esri Satellite + OpenStreetMap tiles, Open-Meteo weather, device compass/magnetometer sensors, offline Plus Code encoder, and AndroidX ExifInterface.

## What's Included in v2
- **Custom App & Stamp Icon**: Built into all launcher mipmap densities (`ic_launcher`, `ic_launcher_round`, adaptive icon) and used as the default badge/stamp icon (`ic_stamp_logo.png`).
- **Classic GPS Map Camera Template** plus Dark Card, Light Card, and Minimal templates.
- **Full Tag Editing Controls**: Show/hide switches for Top Badge, Stamp Icon, Mini-Map, Address, Lat/Long, Plus Code, Date/Time, Notes, Weather Telemetry, Compass/Magnetic Field, and Hidden EXIF.
- **Manual + Auto Fill**: Live GPS, Interactive Map Picker, Offline Plus Code auto-calculation, Esri Satellite / OSM Street map switcher, Open-Meteo weather telemetry (Temp, Wind, Humidity, Pressure), device Compass & Magnetic Field sensors, custom Badge Title, custom Icon swap, and Card Opacity slider.

## Build in GitHub Codespaces + GitHub Actions
```bash
unzip -o GeoTagStudio_v2.zip -d . && rm -f GeoTagStudio_v2.zip
git add -A && git commit -m "Upgrade to GeoTag Studio v2 with custom icon and tag editor" && git push origin main
```
