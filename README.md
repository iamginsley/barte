# Barte

Ausgaben mit Freund:innen teilen – einfach und kostenlos. Barte = **Bar** + **Karte**.

<img src="docs/icon/Default.png" width="96" alt="App-Icon: eine diagonal geteilte Karte">

- SwiftUI, Swift 6 (strict concurrency), iOS 26+, MVVM mit `@Observable`, Projekt per XcodeGen
- **Android** in `android/`: Kotlin, Jetpack Compose, Material 3, mit denselben Funktionen und demselben Backend (siehe [Android](#android))
- Backend **Nhost** (Frankfurt): Anmeldung mit Apple (iOS) bzw. Google (Android), Postgres mit Hasura-Rechten, alle Schreibzugriffe über SQL-Funktionen, Live-Updates über GraphQL-Subscriptions. Kein SDK, die App spricht direkt mit Auth, GraphQL und Functions
- Einladen per Link oder Code; alle Eingeladenen tragen selbst Ausgaben ein, auf iPhone und Android

## Funktionen

| Bereich | Was es kann |
| --- | --- |
| **Gruppen** | Als farbige Karten im Wallet-Stil (Signature-Element), Name, Farbe, Währung pro Gruppe, Personen als einfache Namen (Freund:innen brauchen die App nicht) |
| **Ausgaben** | Betrag, Titel mit automatischem Symbol („Pizza“ → Besteck), wer bezahlt hat, gleichmäßig auf alle oder ausgewählte Personen, Datum, Vorschau des Anteils pro Person |
| **Ausgleichen** | Salden pro Person und die **wenigsten Überweisungen**, mit denen alle quitt sind; „Bezahlt“ verbucht einen Ausgleich. „Erinnern“ bei Geld, das man selbst bekommt: eine Mitteilung an die Person (einmal am Tag, nur an sie, nicht im Verlauf), für Namen ohne App eine Nachricht zum Teilen mit Betrag und PayPal-Link |
| **Abschließen** | Erst wenn alle quitt sind, die Gruppe für alle unter „Abgeschlossen“ ablegen statt löschen; sie bleibt lesbar, zählt nicht mehr in der Übersicht und im Widget und öffnet sich von selbst wieder, sobald jemand eine Ausgabe ändert |
| **Chat** | Ein Chat pro Gruppe (Sprechblase oben rechts); solange niemand sonst die App nutzt, führt er zum Einladen. Der Verlauf läuft als leise Zeilen mit, Nachrichten können sich auf eine Ausgabe beziehen („Im Chat ansprechen“). Eigene Nachrichten in der Kartenfarbe, Zähler für Ungelesenes auf der Karte und am Chat-Symbol, Antworten direkt aus der Mitteilung, stumm schalten pro Gruppe, eigene Nachrichten löschen, fremde melden |
| **Verlauf** | Wer was eingetragen, geändert oder gelöscht hat, wer beigetreten ist (und welchen Namen übernommen hat) und wer gegangen ist, mit Vorher/Nachher; nicht änderbar, auch nicht vom Ersteller. Gelöschte Ausgaben und Ausgleiche lassen sich hier wiederherstellen. Bearbeitete Ausgaben zeigen „bearbeitet“, und jede Ausgabe nennt, wer sie wann eingetragen und zuletzt geändert hat. Geänderte Anteile und Beträge stehen pro Person im Verlauf („Ben: 10,00 € → 25,00 €“). Mitteilungen bei neuen, geänderten (Betrag, Zahler, Aufteilung) und gelöschten Ausgaben und Ausgleichen, beim Beitreten; leise beim Abschließen und Verlassen |
| **Fair Play** | Wie bei Splitwise: alle dürfen Ausgaben eintragen und ändern, aber nichts verschwindet unbemerkt. Niemand löscht eine Gruppe für die anderen, gelöschte Ausgaben lassen sich wiederherstellen, verlassen nur, wenn man quitt ist, abschließen nur, wenn alle quitt sind, und alle bekommen eine Mitteilung, wenn jemand beitritt oder einen eingetragenen Namen übernimmt. Die Regeln prüft der Server (`member_balances`, `is_settled`) |
| **Einladen** | Link oder Code teilen; wer beitritt, übernimmt einen eingetragenen Namen (dann gehören die bisherigen Ausgaben zu ihm) oder kommt neu dazu |
| **Kontoname** | Wer Barte nutzt, heißt in allen Gruppen wie im Konto (`profiles`); ändern nur unter „Über Barte“, dann überall zugleich. Eingetragene Namen ohne App bleiben in der Gruppe änderbar |
| **Konto** | Mit Apple anmelden, abmelden, Konto löschen inkl. Widerruf bei Apple; Gruppe verlassen (mit offenem Betrag erst, wenn man quitt ist); verlässt die letzte Person mit Barte die Gruppe, wird sie gelöscht |

## Das smarte Rechnen

Alle Beträge sind ganze Cent (`Int`), es gibt keine Rundungsfehler.

1. **Aufteilen** (`Split.equal`, `Split.weighted`): gleich große Anteile, nach Anteilen (ein Paar zählt doppelt) oder mit festen Beträgen pro Person. Bei gleichen Anteilen gehen übrige Cent zuerst an die zahlende Person, dann in fester Reihenfolge; nach Anteilen bekommen die größten Reste je einen Cent, bei Gleichstand genauso. Alle Geräte rechnen gleich, und die Summe der Anteile ergibt immer genau den Betrag.
2. **Salden** (`Balances.compute`): Wer bezahlt hat, bekommt den Betrag gutgeschrieben, alle Beteiligten ihren Anteil abgezogen. Die Summe aller Salden ist immer 0.
3. **Vereinfachen** (`Settlement.transfers`): Jede Person mit offenem Saldo braucht mindestens eine Überweisung, und eine Teilgruppe aus k Personen, deren Salden sich zu 0 aufheben, lässt sich mit k − 1 Überweisungen ausgleichen. Das Minimum ist also *n − (größte Anzahl disjunkter Null-Summen-Teilgruppen)*. Barte findet diese Aufteilung exakt mit einer Teilmengen-DP (bis 16 Personen mit offenem Saldo, in Millisekunden) und gleicht jede Teilgruppe aus, indem die größte Schuld mit dem größten Guthaben verrechnet wird. Ab 17 Personen wird nur verrechnet (höchstens n − 1 Überweisungen).

Beispiel aus den Tests: Bei den Salden −8, +6, −2, +3, +4, −3 braucht reines Verrechnen 5 Überweisungen. Barte erkennt, dass sich +3 und −3 direkt aufheben, und kommt mit 4 aus.

Die Tests (`BarteTests/LedgerTests.swift`) vergleichen 300 Zufallsgruppen mit einer Brute-Force-Referenz.

## Setup

1. Xcode 26 oder neuer und [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`)
2. `xcodegen generate`, dann `Barte.xcodeproj` öffnen. Signiert wird mit dem Team `2567P974L9` (`Configs/Project.xcconfig`).

Subdomain und Region des Nhost-Projekts stehen in `Barte/Core/Services/Backend.swift` (öffentlich, kein Secret). Der Demo-Modus funktioniert ohne Server.

### Nhost einrichten

Projekt `Barte` (Subdomain `uenqaayyhyrekjhojdwn`, Region **Frankfurt, eu-central-1**, so steht es in der Datenschutzerklärung). Alles Serverseitige liegt im Repo und wird per Git ausgerollt:

- `nhost/nhost.toml`: Konfiguration (Apple-Anmeldung, Umgebungsvariablen der Functions)
- `nhost/migrations/`: Tabellen und SQL-Funktionen, `nhost/metadata/`: Hasura-Rechte (Rolle `user`) und die Funktionen als Mutations
- `functions/`: `apple-revoke` (Konto löschen) sowie `events/group-event`, `events/chat-message` und `events/reminder` (Mitteilungen, werden nur von Hasura aufgerufen)

1. **Secrets** im Nhost-Dashboard unter *Settings → Secrets* anlegen (nie ins Repo). Im Developer Portal einen Key mit „Sign in with Apple“ **und** „Apple Push Notifications service“ erstellen (`AuthKey_XXXX.p8`):
   - `APPLE_KEY_ID`: die Key ID
   - `APPLE_PRIVATE_KEY`: der Inhalt der `.p8`-Datei

   Für einen eigenen APNs-Key zusätzlich `APNS_KEY_ID` und `APNS_PRIVATE_KEY` als Umgebungsvariablen eintragen; sonst wird der Apple-Key genutzt. Debug-Builds registrieren sich für die Sandbox, TestFlight und App Store für Production.
2. **GitHub verbinden:** *Deployments → Settings → Connect to GitHub*, Repo `iamginsley/barte`, Base Directory `/`, Branch `main`. Jeder Merge nach `main` spielt Konfiguration, Migrationen, Metadaten und Functions ein.
3. **Prüfen** nach dem ersten Deployment: `NHOST_ADMIN_SECRET=… node scripts/test-nhost-api.mjs` legt drei Test-Personen an, prüft Rechte, Fehlermeldungen und Datenformat gegen das echte Projekt und räumt danach auf.
4. **Google und Firebase (für Android):** siehe [Android einrichten](#android-einrichten). Bis dahin bleiben beide ausgeschaltet; die iOS-App bietet nur Apple an.

Einladungslinks zeigen auf `docs/join/` (GitHub Pages). Die Seite zeigt den Code und öffnet die App über `barte://join/<code>`.

**Gratis-Tarif:** Nhost pausiert Gratis-Projekte nach einer Woche ohne Zugriffe. Die Daten bleiben erhalten, das Projekt muss dann im Dashboard wieder gestartet werden. Für den Store-Start ist der Pro-Tarif sinnvoll.

### Tests

```sh
xcodebuild test -project Barte.xcodeproj -scheme Barte -destination 'platform=iOS Simulator,name=iPhone 17 Pro'
./scripts/test-migrations.sh                         # SQL: Migrationen + Funktions-Tests auf lokalem Postgres (brew install postgresql@17)
(cd functions && npm install && npm test)            # Nhost Functions apple-revoke, events/group-event, events/chat-message und events/reminder (vitest)
NHOST_ADMIN_SECRET=… node scripts/test-nhost-api.mjs # Hasura-Rechte gegen das echte Projekt
```

### Demo-Modus (nur Debug)

Launch-Argumente für Screenshots und Tests, ohne Server, mit Beispieldaten im Speicher:

| Flag | Wirkung |
| --- | --- |
| `-BarteDemo` | Beispielgruppen, angemeldet als Dominik |
| `-BarteEmpty` | zusammen mit `-BarteDemo`: ohne Gruppen starten |
| `-BarteSignedOut` | zusammen mit `-BarteDemo`: Anmeldebildschirm zeigen |
| `-BarteGroup <n>` | n-te Karte öffnen (0 = oberste) |
| `-BarteSheet settle\|expense\|group\|about\|invite\|join` | zusätzlich ein Sheet öffnen (`join` zeigt eine Beispiel-Einladung) |
| `-AppleLanguages (en) -AppleLocale en_US` | auf Englisch, mit englischen Beispieldaten |

## Android

Kotlin, Jetpack Compose und Material 3, ab Android 9 (API 28), Anwendungs-ID `com.iamginsley.barte`. Dieselben Gruppen wie auf dem iPhone: gleiche SQL-Funktionen, gleiche Links (`barte://…`), gleiche Rechenregeln. Die farbigen Karten sind auf beiden gleich, alles andere folgt Android: Farben aus dem Hintergrundbild (Material You), schwebende Knöpfe, Zurück-Geste. Kein SDK für das Backend, nur OkHttp.

```sh
cd android
cp local.example.properties local.properties   # sdk.dir eintragen; GOOGLE_WEB_CLIENT_ID, sobald es sie gibt
./gradlew installDebug                         # braucht JDK 17+, z. B. das aus Android Studio
./gradlew testDebugUnitTest                    # Rechnen, Verlauf, Nhost-Client, Formulare
./scripts/ledger-vectors.sh                    # nach Änderungen an Ledger.swift: Vergleichsdaten neu erzeugen
```

`LedgerVectorsTest` vergleicht Anteile, Salden und Überweisungen von 200 Zufallsgruppen mit den Ergebnissen des Swift-Codes. Beide Apps müssen auf den Cent gleich rechnen, weil jedes Gerät selbst rechnet.

### Android einrichten

Ohne diese Schritte läuft nur der Demo-Modus: Die Anmeldung meldet „noch nicht eingerichtet“, Mitteilungen sind aus.

1. **Google-Anmeldung:** in der Google Cloud Console den Zustimmungsbildschirm einrichten und zwei OAuth-Client-IDs anlegen:
   - *Webanwendung*: Die Client-ID kommt als `GOOGLE_WEB_CLIENT_ID` in `android/local.properties`, das Client-Secret als `GOOGLE_CLIENT_SECRET` in die Nhost-Secrets. Danach die vorbereiteten Zeilen bei `auth.method.oauth.google` in `nhost/nhost.toml` einsetzen
   - *Android*: Paketname `com.iamginsley.barte` und der SHA-1-Fingerabdruck des Signaturschlüssels (Debug: `./gradlew signingReport`; für den Play Store zusätzlich der Fingerabdruck der Play-App-Signatur)
2. **Mitteilungen:** ein Firebase-Projekt mit der Android-App `com.iamginsley.barte` anlegen, `google-services.json` nach `android/app/` legen (git-ignoriert). Aus dem Schlüssel des Dienstkontos (*Projekteinstellungen → Dienstkonten*) die Nhost-Secrets `FCM_PROJECT_ID`, `FCM_CLIENT_EMAIL` und `FCM_PRIVATE_KEY` anlegen und den vorbereiteten Block oben in `nhost/nhost.toml` einkommentieren
3. **Play Store:** einen Upload-Schlüssel erzeugen und `android/keystore.properties` anlegen (git-ignoriert): `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. Dann baut `./gradlew bundleRelease` das signierte Paket

**Reihenfolge:** erst die Secrets anlegen, dann `nhost.toml` ändern. Ein Secret, das dort steht, aber fehlt, lässt das ganze Deployment scheitern, auch für das iPhone.

### Demo-Modus (nur Debug)

`adb shell am start -n com.iamginsley.barte/.app.MainActivity --ez demo true`, dazu:

| Schalter | Wirkung |
| --- | --- |
| `--ez empty true`, `--ez signedOut true` | ohne Gruppen starten, Anmeldebildschirm zeigen |
| `--ei group <n>` | n-te Karte öffnen (0 = oberste) |
| `--es screen settle\|expense\|edit\|invite\|history\|chat\|group` | mit `group`: zusätzlich diesen Bildschirm öffnen |
| `--es screen group\|about\|payment\|join\|code` | ohne `group`: neue Gruppe, Über Barte, Zahlungsdaten, Beispiel-Einladung, Code eingeben |
| `--ez push true`, `--ez widget true` | Beispiel-Mitteilungen zeigen, Widget mit Beispieldaten anbieten |

### Aufbau

```
android/app/src/
  main/java/com/iamginsley/barte/
    app/                AppState (wie AppModel), Navigation, MainActivity, BarteApplication
    core/model/         Ledger, Money, Dates, SplitGroup, GroupEvent, Chat, Links, PaymentDetails
    core/repository/    GroupRepository mit der Nhost-Umsetzung und den Datenformaten
    core/service/       NhostSession, NhostApi, Http, AccountService (Google), PushTokens, Notifications, WidgetSync
    design/             Theme, GroupCard (Signature), BarteLogo, Avatar, gemeinsame Bausteine
    feature/<Name>/     ein Ordner pro Funktion mit Screen und ViewModel
    widget/             Widget „Saldo“ (Glance)
  main/res/values/      Texte auf Deutsch (Standard), values-en/ auf Englisch
  debug/                Demo-Daten und Startschalter, nicht im Release
  test/                 Unit-Tests
```

- **Konto löschen** ruft direkt `delete_my_account` auf; bei Google gibt es nichts zu widerrufen
- **Mitteilungen:** Android-Geräte melden sich mit `register_android_device` an (`device_tokens.platform = 'android'`). `functions/_lib/push.ts` schickt an iPhones über APNs und an Android über FCM. Es sind reine Datennachrichten: Die App baut die Mitteilung selbst, mit eigenen Kanälen, Antwortfeld im Chat und ohne Ton für den Chat, der gerade offen ist

## Projektstruktur

```
Barte/
  App/            App-Einstieg, AppModel (Anmeldung, Gruppen, Live-Updates), RootView
  Core/
    Models/       Money, Ledger (Split, Balances, Settlement), SplitGroup, PaymentDetails, ExpenseIcon, Invite, LocalDay
    Repositories/ GroupRepository (Nhost)
    Services/     Backend, NhostSession (Anmeldung), NhostAPI (GraphQL, Functions, Subscriptions), AppleReauthentication, Notifications (Push), WidgetSync, Preferences
    Demo/         DemoData, DemoGroupRepository
  Design/         Theme, GroupCard (Signature), BarteLogo, MemberAvatar
  Features/       Auth, Groups, GroupDetail (inkl. Einladen), Join, Expense, SettleUp, Payment, About
  Resources/      Assets (Farb-Tokens), AppIcon.icon, PrivacyInfo
BarteWidgets/     Widget „Saldo“ (klein, mittel, Sperrbildschirm), liest den Snapshot aus der App Group
Shared/           Widget-Snapshot und barte://-Links, in App und Widget
android/          Android-App (Kotlin, Jetpack Compose), siehe oben
BarteTests/       Swift-Testing-Suites für Geld, Aufteilung, Salden, Vereinfachen, Einladungen, Tage
nhost/            Konfiguration, Migrationen, Hasura-Metadaten, SQL-Tests
functions/        Nhost Functions apple-revoke, events/group-event, events/chat-message und events/reminder mit Tests
scripts/          SQL-Tests auf lokalem Postgres, API-Prüfung gegen das echte Projekt
docs/             Datenschutz (Deutsch, Englisch) und Einladungsseite (GitHub Pages), App-Store-Texte, Icon-Vorschau
```

## Design

- Native Listen, Sheets und Navigationsleisten; Liquid Glass kommt vom System, eigenes Glas nur am schwebenden „Ausgabe“-Knopf
- Farben als Tokens im Asset-Katalog, die auf Systemfarben zeigen. Akzent ist Systemblau. Grün und Rot für Salden nutzen Apples Werte für „Kontrast erhöhen“ (≥ 4,5:1)
- Kartenfarben werden pro Farbe so weit abgedunkelt, dass weißer Text in Hell und Dunkel mindestens 4,5:1 erreicht
- System-Schrift, Rounded nur für große Beträge und Titel; Beträge `monospacedDigit`; Dynamic Type überall
- Easter Egg: Tippe in „Über Barte“ ein paar Mal auf das Logo. Und schreib mal „Dackel“ als Ausgabe.

## Sprachen

Deutsch ist Entwicklungssprache und Standard, Englisch kommt, wenn das iPhone auf Englisch steht (jede andere Sprache: Deutsch).

- Texte liegen in String Catalogs: `Barte/Resources/Localizable.xcstrings`, `Barte/Resources/Demo.xcstrings` (Beispieldaten) und `BarteWidgets/Localizable.xcstrings`. Literale in `Text`, `Button`, `Label` usw. landen beim Bauen automatisch darin, im Code zusammengesetzte Texte brauchen `String(localized:)`. Zahlen mit Plural-Varianten („1 neue Nachricht“ / „3 neue Nachrichten“)
- Englisch steht in `scripts/translations_en.py`: neue Schlüssel dort ergänzen und `python3 scripts/translations_en.py` laufen lassen. Der Test „English“ schlägt fehl, solange ein Schlüssel kein Englisch hat
- Beträge und Daten folgen Sprache und Region des iPhones („12,50 €“, „€12.50“)
- Mitteilungen schreibt der Server: Die App schickt mit dem Push-Token ihre Sprache und die Region (`device_tokens.language`, z. B. `en-GB`), `functions/_lib/messages.ts` formuliert pro Gerät auf Deutsch oder Englisch
- Das Wortspiel „Bar oder mit Karte?“ gibt es nur auf Deutsch; Englisch sagt „Cash or card? Barte does the math.“
- Die Swift-Tests laufen auf Deutsch (Testsprache im Schema); Datenschutz auf Englisch unter `docs/privacy.md`, die Einladungsseite folgt der Browsersprache

## Datenmodell

- `profiles`: der Kontoname. `create_group`, `join_group`, `set_my_name` und `sync_my_name` (nach jeder Anmeldung) halten alle verknüpften `members` auf diesem Namen; `rename_member` lehnt verknüpfte Personen ab
- `groups`, `members` (Name, optional verknüpft mit einem Konto über `user_id`), `expenses` (Betrag in Cent, `spent_on` als Wandzeit-Tag des eintragenden iPhones, `participant_ids`, `split_kind` und `split_values` in derselben Reihenfolge wie die Beteiligten)
- `payment_details` (PayPal.me, IBAN, Kontoinhaber:in) sieht nur, wer mit der Person in einer Gruppe ist; `device_tokens` (mit Sprache für die Mitteilungen) lesen nur die Functions `events/group-event` und `events/chat-message`
- `group_events`: der Verlauf. Trigger auf `expenses`, `groups` und `members` schreiben jede Änderung mit Vorher/Nachher, Person und Zeit in dieselbe Transaktion; ein weiterer Trigger verbietet Ändern und Löschen (außer zusammen mit der Gruppe). Jeder neue Eintrag löst über einen Hasura-Event-Trigger (`NHOST_WEBHOOK_SECRET`) `events/group-event` aus, das die Mitteilungen verschickt. So kann keine App eine Änderung durchführen, ohne dass die anderen davon erfahren
- `reminders`: Erinnerungen aus „Ausgleichen“. Geschrieben nur über `remind` (nur wer Geld bekommt, an wen schuldet, höchstens bis zum offenen Betrag, einmal in 20 Stunden pro Person; Einträge älter als 7 Tage werden dabei gelöscht). Keine Leserechte; jeder neue Eintrag löst `events/reminder` aus, das nur die erinnerte Person benachrichtigt, mit Link auf „Ausgleichen“
- `chat_messages` und `chat_states`: der Chat. Geschrieben wird nur über `send_message` (Id von der App, damit ein Wiederholen nichts doppelt), `delete_message` (nur eigene, hinterlässt einen Platzhalter), `mark_chat_read` und `set_chat_muted`. `groups.unread_messages` ist ein berechnetes Feld mit der Hasura-Session. Jede neue Nachricht löst `events/chat-message` aus, das alle anderen benachrichtigt, die den Chat nicht stumm geschaltet haben. Konto löschen löscht die eigenen Nachrichten
- Lesen nur über die Hasura-Rechte der Rolle `user` (eigene Gruppen, deren Personen und Ausgaben), Schreiben nur über SQL-Funktionen wie `create_group`, `join_group`, `save_expense`, `delete_my_account`. Hasura reicht die Sitzung als `hasura_session` an die Funktionen weiter; Fehler kommen als SQLSTATE 22000 mit dem Hinweis (z. B. `not_member`) als Meldung in der App an
- Gerechnet wird in der App (`Ledger.swift`), damit alle Geräte dasselbe Ergebnis zeigen. Eine Android-App muss `Split.equal` und `Split.weighted` genauso umsetzen: Cent-Reste zuerst an die zahlende Person, dann nach der UUID in Großbuchstaben sortiert (bei Anteilen zuerst nach dem größten Rest).

## Datenschutz

Anmeldung mit Apple, Daten bei Nhost in Frankfurt, keine Werbung und kein Tracking. Eine Gruppe sehen nur ihre Mitglieder. Siehe [docs/datenschutz.md](docs/datenschutz.md).
