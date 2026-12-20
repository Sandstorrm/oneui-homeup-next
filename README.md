# HomeUp Next

All of my One UI home screen modules in one Xposed app, with one Vector entry and one settings app.
Built for Galaxy S26 Ultra, One UI 9.5, Vector (LSPosed successor), legacy Xposed API 82.
Not affiliated with Samsung or Good Lock's Home Up.

| Feature | What it does | Was |
|---|---|---|
| **Unlock animation** | Home screen icons fly in, iPhone style, when you unlock. Styles, speed, spread, fade, dock. | `oneui-ios-unlock-animation` |
| **App open animation** | Eleven open/close styles. Depth (default): icons around the tapped app fly outward and the home screen (and wallpaper) blurs, then settle back on close. Genie, Circular reveal, Card flip, Cube turn, Zoom and blur, Slide, Fold, Fall and bounce, Dissolve and Bounce into icon animate the app window itself. | `oneui-app-open-animation` |
| **Page effects** | Cylinder Reborn's 62 Lua effects (cube, stairs, spin, wave...) on home screen page swipes, alone, combined or random. | `oneui-cylinder` |
| **Gravitation** | Shake the phone and the icons come loose, fall with tilt gravity, collide and spin. Shake again to put them back. | `oneui-gravitation` |
| **Task changer** | Twelve extra styles for the recent apps cards (cover flow, carousel, cube, arc, fan, depth, wave, tumble, spiral, accordion, elastic, 3D cube), five opening animations, four swipe-to-close effects (shrink, spin away, fling back, dissolve), cards that swing with the swipe, and dim / blur / black-and-white for the side cards. Works on top of One UI's and Home Up's own layouts. | new |
| **Media output** | Restyles One UI's media output panel (it lives in SystemUI): overall panel opacity, the highlight behind the selected device, accent colour of the controls, and the corner radius when the panel floats. Applies the next time the panel opens. By default it also makes the media player's output button and the "Media output" button under the brightness slider open the media output list inside the quick panel's Compose detail card, the same frame the Wi-Fi and Bluetooth details use, instead of the full media output scene; by default the card shows a player (album art, title, progress, previous / play / next) above the device list. The roundness of the player's bottom corners can be changed or turned off. | new |

The hooks are the same code as the standalone modules, moved into one app. Each feature has its own
screen with its options and live preview (unlock, app open, page effects, Gravitation). The main
screen is laid out like Good Lock's Home Up: a master On/Off switch and a grid of tinted cards, one
per feature, each with its own switch. The master switch turns every feature off and remembers
which ones were on, so turning it back on restores them. The "Back up and restore" card saves
every feature's settings (and the master switch) to one JSON file you pick, and restores from it.

## Install

**Moving from the separate modules:** HomeUp Next has a new package name
(`dev.stormovar.homeupnext`), so uninstall the old ones once: *iOS Unlock Animation*, *App Open Animation*,
*Cylinder for One UI* and *Gravitation* (`dev.stormovar.iosunlock`, `dev.stormovar.appopen`,
`dev.stormovar.cylinder`, `dev.stormovar.gravitation`). If both are left on, every effect runs twice.
Their settings don't carry over; HomeUp Next starts at the defaults.

1. Download `HomeUp-Next.apk` from the [latest release](../../releases/tag/latest) and install it.
   Every build is signed with the same committed key (`signing/release.jks`), so updates install over
   the previous one.
2. In Vector, enable **HomeUp Next** and make sure both are ticked in its scope:
   - **One UI Home** (`com.sec.android.app.launcher`): all four features.
   - **System Framework** (`android`): only for the unlock animation, it hides the launcher screenshot
     that briefly flashes the icons before they fly in.
   - **System UI** (`com.android.systemui`): only for Media output.
3. Reboot once (System Framework changes need it). After that, a force stop of One UI Home is enough
   for updates.
4. Open HomeUp Next, switch features on or off, tap one for its options and preview.

Over adb with root, the same steps: `/data/adb/lspd/cli modules enable dev.stormovar.homeupnext`,
then scope `com.sec.android.app.launcher/0` and `android/0`.

Gravitation test without shaking:
`adb shell am broadcast -a dev.stormovar.homeupnext.gravitation.TOGGLE -p com.sec.android.app.launcher`

## Layout

```
dev.stormovar.homeupnext
├── HomeUpHook        single xposed_init entry, hands each package to every feature's hook
├── HomeActivity      main screen: master switch + grid of feature cards
├── ui/               shared Material 3 Expressive kit (M3, switch, slider, replay button)
├── unlock/           MainHook, UnlockAnimator, Anim, settings + provider
├── appopen/          MainHook, DepthAnimator, StyleTransitions (window styles), StyleMath, Config, settings + provider
├── cylinder/         MainHook, PageEffects, Lua engine/, preview pager, settings + provider
├── gravitation/      MainHook, GravityController, Physics, preview, settings + provider
├── mediaoutput/      MainHook + CardCompose + PlayerHeader (run in SystemUI), Config, settings + provider
└── taskchanger/      MainHook, RecentsFx (finds the cards), CardEngine + Fx (styles), preview, settings + provider
```

### How the task changer styles work

The hook watches every One UI Home window (`WindowManagerGlobal.addView`) with a pre-draw listener. It
finds the task changer by its thumbnails (`com.honeyspace.common.taskscene.TaskSceneView`, or any view
named like a task card if that class is missing): their lowest common parent is the card list, and its
children that hold a thumbnail are the cards. Each frame, a card's distance from the middle (in cards)
picks its transform, which goes into the card's **animation matrix** and its colours into its **render
effect**. RenderNode applies the animation matrix outside the card's own transform, so it lands on top of whatever
One UI is doing to the card (Home Up's tilt, a card being swiped away). A card pushed up (or sideways in a vertical
list) further than its neighbours drives the swipe-to-close effect, and the scroll speed drives Elastic and the
swing. One UI never uses either, so nothing fights over them, hit-testing is unchanged, and turning the
feature off puts every card back exactly. App icons and labels sitting on or just above a card get the
same transform. The settings screen shows what the hook found the last time the task changer opened.

Each feature keeps its own settings file and provider (`content://dev.stormovar.homeupnext.<feature>`),
which its hook reads inside One UI Home. Debug logs (app open, page effects) are saved from each
feature's screen to Downloads. Vector log prefixes: `IosUnlock:`, `AppOpenAnim:`, `Cylinder:`,
`Gravitation:`, `TaskFx:`, `HomeUpNext:`.

## Credits

- Page effects: Cylinder by Reed Weichler, [Cylinder Reborn](https://github.com/ryannair05/Cylinder-Reborn) by Ryan Nair, and the script
  authors (folder names), MIT licensed, see `app/src/main/assets/cylinder/LICENSE.txt`.
  Run by [LuaJ](https://github.com/luaj/luaj) (MIT).
- Gravitation: port of the iOS tweak [Gravitation](https://github.com/kritanta-ios-tweaks/Gravitation)
  by Kritanta.
