# NBW3: Battery & Memory Widget App

An Android utility app that brings several everyday phone tools together. It began around battery and memory widgets and is still in early development.

Package: `com.mifamiliaz.nbw3`

## Features

- **Battery and memory widgets**, with their own settings
- **Clipboard History**, with folders, tags, a trash, earlier versions, a floating overlay and JSON export/import
- **Notification History**, with alerts on chosen phrases, backups and HTML reports
- **Floating Multi-action Button**, with an expanded pie menu, screenshots and screen text copying
- **Last Activity history**, with per-app filters
- **Screen rotation control** for apps
- **Time announcer** and unplugged-charger alerts
- Settings export and import, and application logs

## Privacy

The app's manifest does not request the internet permission.

It can still handle very sensitive data, including copied text (which may contain passwords), notifications, screenshots and location. Enable only the features you need.

## Permissions

Some features need extra access, which you grant in Android settings:

| Access | Used for |
|---|---|
| Notification access | Notification History and alerts |
| Accessibility services | Touch and app detection, copying screen text, helping capture the clipboard |
| Display over other apps | Floating button, overlays and alert windows |
| Usage access | Knowing which apps were used |
| Location | Adding location details to screenshots |
| Storage | Saving screenshots, logs and exports |
| Root (optional) | Some clipboard, screenshot and rotation functions |

## Building

NBW3 is a Sketchware project. The Java sources are in `.sketchware/data/608/files/java/`, and the manifest is in `.sketchware/data/SourceEdited/608/`.

## Status

Early stage. Some recent changes have not yet been compiled or tested on a device, so check the changelogs in `.sketchware/changelogs/` before relying on a build.

## Contributing

Bug reports and suggestions are welcome. Please include your phone model, Android version and the steps to reproduce the problem. Remove personal data from any logs or screenshots you share.

## License

NBW3 is released under the GNU General Public License v3.0. See [LICENSE](LICENSE). Bundled fonts and sounds may have their own licenses.
