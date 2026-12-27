# Nightsky panel for Termux:X11

This fork adds Nightsky Streaming's bottom-screen keyboard and trackpad to Termux:X11, below the X11 screen.

- The panel is in `lorie/src/main/java/com/termux/x11/nightsky`. It knows nothing about Termux:X11 and reports to
  `NightskyPanel.Sink`, which `MainActivity` implements.
- `MainActivity.updateNightskyPanel()` shows and sizes it. The X11 screen gets exactly the space between the camera and
  the panel, with the display resolution mode set to native or scaled.
- Settings: Preferences > Nightsky keyboard and trackpad. Back shows and hides the panel.
- `RefreshRate` asks Android for up to 120 Hz, since some phones hold an app that states no preference at 60 Hz. The
  same settings page can turn this off or allow the display's highest rate.
- It needs no new permissions, uses no network, and keeps copied texts in memory only.
- The keys assume a US keyboard layout in the X11 session.

The panel is ported from Nightsky Streaming Build 431. Both projects are under the GNU GPL version 3.

Builds are numbered in `lorie/version.gradle` (`nightsky3`). Never use a number containing 2, 6 or 8, and skip 13.
