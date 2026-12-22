# 0006: Theme and language are not stored in DataStore

The blueprint keeps settings in DataStore, and Stage 2 builds that. Three choices are the exception, because the app needs them before it draws its first frame and DataStore can only answer later. Waiting for it would flash the wrong theme or language at every start.

- **Theme and wallpaper colors** are in a small preferences file, read once at start. From Android 12 the theme is also given to the system, which draws the launch screen.
- **Language, Android 13 and later:** Android keeps it. It also appears under Ta7weel in the phone's own settings.
- **Language, Android 10 to 12:** the same preferences file. Every activity must call `LanguageSettings.wrap` in `attachBaseContext`, including the share screen in Stage 4.

Stage 2 puts all other settings in DataStore. Its backup rules should include `appearance.xml`.
