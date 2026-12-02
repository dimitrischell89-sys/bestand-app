# Bestand – Profile

Android-App für den Profil-Bestand: Profile fotografieren (automatisch zentriert, schwarz-weiß),
Stückzahl und Länge erfassen, Excel- und PDF-Liste erzeugen.

- Web-Oberfläche: `app/src/main/assets/www/index.html`
- Android-Hülle: `app/src/main/java/de/bestand/profile/MainActivity.java`
- Jeder Push auf `main` baut die APK über GitHub Actions (Reiter **Actions** → letzter Lauf → Artefakt *Bestand-apk*).
- Dateien landen unter *Download/Bestand*.

## Signatur

Der Signierschlüssel liegt verschlüsselt in `app/bestand.keystore.enc`.
Das Passwort steht als Secret `KEYSTORE_PASS` in den Repository-Einstellungen
(Settings → Secrets and variables → Actions). Ohne dieses Secret schlägt der Build fehl.
