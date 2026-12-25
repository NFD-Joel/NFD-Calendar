# NFD Calendar

Kalender für Android 11+ und GrapheneOS. Läuft ganz ohne Server, ohne Internet und ohne Google-Dienste.

**Stand:** 0.2, frühe Testversion. Richte gleich die Sicherung ein.

- Jahr, Monat, Tag und Liste. Hochwischen oder Reinzoomen führt tiefer hinein, Runterwischen oder Rauszoomen wieder heraus
- Termine mit Wiederholung, mehreren Erinnerungen, Ort und Notiz. Bei Serien nur einen, alle folgenden oder alle ändern
- Aufgaben zum Abhaken. Was offen bleibt, wandert auf heute
- Feste Wochenzeiten für Arbeit oder Schule, fallen in Ferien und an Feiertagen aus
- Geburtstage, auf Wunsch auch aus den Kontakten. Feiertage für 14 Länder. Alles einzeln abschaltbar
- Einzelne Termine sperren: Fingerabdruck oder PIN des Handys, in der Sicherung nur verschlüsselt mit eigenem Passwort
- Zwei Widgets: nächste Termine und Monat
- Mehrere auswählen: halten und ziehen. Verschieben, Kopieren, Löschen
- Eigene Kalender mit Farben, Farbakzente zum Abschalten, App-Icon in 16 Farben, Startansicht wählbar
- Suche, Papierkorb, Rückgängig
- Automatische Sicherung als .ics-Datei, die jede Kalender-App lesen kann. Import solcher Dateien

## Installieren und aktualisieren

In [Obtainium](https://github.com/ImranR98/Obtainium) "Add App" wählen und diese Adresse eintragen:

```
https://github.com/NFD-Joel/NFD-Calendar
```

## Geplant

Abgleich mit eigenem Server (Docker).

## Wo was steht

- `core/`: Wiederholungen, Feiertage, Sicherung. Ohne Android, mit Tests
- `data/`: Datenbank, Erinnerungen, gewählter Ordner
- `ui/`: Bildschirme
- `app.properties`: Name, ID, Version, erlaubte Berechtigungen
