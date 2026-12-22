# UI assets

`bake_assets.py` renders everything physical in the app (housing materials, keys, shutter buttons, 40 cameras, icon art) into
`app/src/main/res/drawable-nodpi`. Needs numpy, scipy and pillow; about 25 s on 4 cores.

```
python3 tools/ui/bake_assets.py                      # everything
python3 tools/ui/bake_assets.py sheet.jpg cam_       # only the cameras, plus a contact sheet
```

The renderer is shared with the sister app RetroTape. Fonts: Barlow, Share Tech Mono, VT323 (OFL, see `docs/licenses`).

## Looking at the real screens without a phone

```
RETROCAM_SHOTS=/tmp/shots RETROCAM_PHOTO=/tmp/photo.jpg ./gradlew :app:testDebugUnitTest --tests '*ScreenshotTool*'
```
draws the real composables (screens, print and shutter frames) to PNG with Robolectric. Without the variable the class is skipped.
