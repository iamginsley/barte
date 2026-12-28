# Barte

Ausgaben mit Freund:innen teilen – einfach und kostenlos. Barte = **Bar** + **Karte**.

<img src="docs/icon/Default.png" width="96" alt="App-Icon: eine diagonal geteilte Karte">

- SwiftUI, Swift 6 (strict concurrency), iOS 26+, MVVM mit `@Observable`, Projekt per XcodeGen
- Backend **Supabase** (Frankfurt): Anmeldung mit Apple (iOS) bzw. Google (später Android), Postgres mit Row Level Security, alle Schreibzugriffe über SQL-Funktionen, Live-Updates über Realtime, Mitteilungen über eine Edge Function
- Einladen per Link oder Code; alle Eingeladenen tragen selbst Ausgaben ein, auf iPhone und später Android

## Funktionen

| Bereich | Was es kann |
| --- | --- |
| **Gruppen** | Als farbige Karten im Wallet-Stil (Signature-Element), Name, Farbe, Währung pro Gruppe, Personen als einfache Namen (Freund:innen brauchen die App nicht) |
| **Ausgaben** | Betrag, Titel mit automatischem Symbol („Pizza“ → Besteck), wer bezahlt hat, gleichmäßig auf alle oder ausgewählte Personen, Datum, Vorschau des Anteils pro Person |
| **Ausgleichen** | Salden pro Person und die **wenigsten Überweisungen**, mit denen alle quitt sind; „Bezahlt“ verbucht einen Ausgleich. „Erinnern“ bei Geld, das man selbst bekommt: eine Mitteilung an die Person (einmal am Tag, nur an sie, nicht im Verlauf), für Namen ohne App eine Nachricht zum Teilen mit Betrag und PayPal-Link |
| **Abschließen** | Erst wenn alle quitt sind, die Gruppe für alle unter „Abgeschlossen“ ablegen statt löschen; sie bleibt lesbar, zählt nicht mehr in der Übersicht und im Widget und öffnet sich von selbst wieder, sobald jemand eine Ausgabe ändert |
| **Chat** | Ein Chat pro Gruppe (Sprechblase oben rechts); solange niemand sonst die App nutzt, führt er zum Einladen. Der Verlauf läuft als leise Zeilen mit, Nachrichten können sich auf eine Ausgabe beziehen („Im Chat ansprechen“). Eigene Nachrichten in der Kartenfarbe, Zähler für Ungelesenes auf der Karte und am Chat-Symbol, Antworten direkt aus der Mitteilung, stumm schalten pro Gruppe, eigene Nachrichten löschen, fremde melden |
| **Verlauf** | Wer was eingetragen, geändert oder gelöscht hat, wer beigetreten ist (und welchen Namen übernommen hat) und wer gegangen ist, mit Vorher/Nachher; nicht änderbar, auch nicht vom Ersteller. Gelöschte Ausgaben und Ausgleiche lassen sich hier wiederherstellen. Bearbeitete Ausgaben zeigen „bearbeitet“. Mitteilungen bei neuen, geänderten (Betrag, Zahler, Aufteilung) und gelöschten Ausgaben und Ausgleichen, beim Beitreten; leise beim Abschließen und Verlassen |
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
3. `cp Config.example.xcconfig Config.xcconfig` und Adresse und Key des Supabase-Projekts eintragen (git-ignoriert). Ohne die Datei laufen Tests und Demo-Modus, Release-Builds brechen mit einer Meldung ab.

### Supabase einrichten

Region **Frankfurt (eu-central-1)**, so steht es in der Datenschutzerklärung. Alles Serverseitige liegt unter `supabase/`:

- `migrations/`: Tabellen, Regeln und Verlauf, SQL-Funktionen, Zugriffsrechte (RLS), Mitteilungen
- `functions/`: `apple-revoke` (Konto löschen) und `notify` (Mitteilungen, wird nur von der Datenbank aufgerufen)

1. Projekt auf [supabase.com](https://supabase.com) anlegen, dann mit der [Supabase CLI](https://supabase.com/docs/guides/cli):
   ```sh
   supabase login
   supabase link --project-ref <project-ref>
   supabase db push
   supabase functions deploy
   ```
2. **Authentication › Sign In / Providers › Apple** aktivieren und bei *Client IDs* `com.iamginsley.barte` eintragen. Für die Anmeldung in der App braucht es kein Secret.
3. **Secrets der Functions.** Im Developer Portal einen Key mit „Sign in with Apple“ **und** „Apple Push Notifications service“ erstellen (`AuthKey_XXXX.p8`, nie ins Repo). Das Webhook-Secret ist ein selbst gewählter langer Zufallswert, z. B. aus `openssl rand -hex 32`:
   ```sh
   supabase secrets set APPLE_TEAM_ID=2567P974L9 APPLE_CLIENT_ID=com.iamginsley.barte APPLE_KEY_ID=<Key-ID>
   supabase secrets set APPLE_PRIVATE_KEY="$(cat ~/Downloads/AuthKey_XXXXXXXXXX.p8)"
   supabase secrets set BARTE_WEBHOOK_SECRET=<Zufallswert>
   ```
   Für einen eigenen APNs-Key zusätzlich `APNS_KEY_ID` und `APNS_PRIVATE_KEY`; sonst wird der Apple-Key genutzt. Debug-Builds registrieren sich für die Sandbox, TestFlight und App Store für Production.
4. **Mitteilungen einschalten.** Die Datenbank braucht Adresse und Secret der Function, im SQL Editor (landet verschlüsselt im Vault). Ohne diese Einträge werden keine Mitteilungen verschickt, alles andere funktioniert:
   ```sql
   select vault.create_secret('https://<project-ref>.supabase.co/functions/v1/notify', 'barte_notify_url');
   select vault.create_secret('<derselbe Zufallswert>', 'barte_webhook_secret');
   ```
5. **Prüfen** mit `scripts/test-supabase-api.ts` (Aufruf steht im Skript): legt drei Test-Personen an, prüft Rechte, Fehlermeldungen, Datenformat und Live-Updates gegen das echte Projekt und räumt danach auf. Danach den Provider *Email* deaktivieren, die App nutzt nur Apple.

**Eigener Server statt Supabase Cloud:** Supabase lässt sich selbst betreiben. Migrationen, Functions und App bleiben gleich, nur Adresse und Key in `Config.xcconfig`, die Secrets und der Vault-Eintrag ändern sich (und die Datenschutzerklärung).

**Gratis-Tarif:** Supabase pausiert Gratis-Projekte nach einer Woche ohne Zugriffe. Für den Store-Start ist der Pro-Tarif sinnvoll.

Einladungslinks zeigen auf `docs/join/` (GitHub Pages). Die Seite zeigt den Code und öffnet die App über `barte://join/<code>`.

### Tests

```sh
xcodebuild test -project Barte.xcodeproj -scheme Barte -destination 'platform=iOS Simulator,name=iPhone 17 Pro'
./scripts/test-migrations.sh                         # SQL: Migrationen + Funktions-Tests auf lokalem Postgres (brew install postgresql@17)
deno test --no-lock --allow-net=registry.npmjs.org,jsr.io --allow-env supabase/functions   # Edge Functions apple-revoke und notify
# scripts/test-supabase-api.ts prüft das echte Projekt, siehe „Supabase einrichten“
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

## Projektstruktur

```
Barte/
  App/            App-Einstieg, AppModel (Anmeldung, Gruppen, Live-Updates), RootView
  Core/
    Models/       Money, Ledger (Split, Balances, Settlement), SplitGroup, PaymentDetails, ExpenseIcon, Invite, LocalDay
    Repositories/ GroupRepository (Supabase)
    Services/     Backend (Client und Fehlertexte), Wire (JSON-Format), LiveUpdates (Realtime), AppleReauthentication, Notifications (Push), WidgetSync, Preferences
    Demo/         DemoData, DemoGroupRepository
  Design/         Theme, GroupCard (Signature), BarteLogo, MemberAvatar
  Features/       Auth, Groups, GroupDetail (inkl. Einladen), Join, Expense, SettleUp, Payment, About
  Resources/      Assets (Farb-Tokens), AppIcon.icon, PrivacyInfo
BarteWidgets/     Widget „Saldo“ (klein, mittel, Sperrbildschirm), liest den Snapshot aus der App Group
Shared/           Widget-Snapshot und barte://-Links, in App und Widget
BarteTests/       Swift-Testing-Suites für Geld, Aufteilung, Salden, Vereinfachen, Einladungen, Tage
supabase/         Migrationen, SQL-Tests, Edge Functions apple-revoke und notify mit Tests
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
- Mitteilungen schreibt der Server: Die App schickt mit dem Push-Token ihre Sprache und die Region (`device_tokens.language`, z. B. `en-GB`), `supabase/functions/notify/messages.ts` formuliert pro Gerät auf Deutsch oder Englisch
- Das Wortspiel „Bar oder mit Karte?“ gibt es nur auf Deutsch; Englisch sagt „Cash or card? Barte does the math.“
- Die Swift-Tests laufen auf Deutsch (Testsprache im Schema); Datenschutz auf Englisch unter `docs/privacy.md`, die Einladungsseite folgt der Browsersprache

## Datenmodell

- `profiles`: der Kontoname. `create_group`, `join_group`, `set_my_name` und `sync_my_name` (nach jeder Anmeldung) halten alle verknüpften `members` auf diesem Namen; `rename_member` lehnt verknüpfte Personen ab
- `groups`, `members` (Name, optional verknüpft mit einem Konto über `user_id`), `expenses` (Betrag in Cent, `spent_on` als Wandzeit-Tag des eintragenden iPhones, `participant_ids`, `split_kind` und `split_values` in derselben Reihenfolge wie die Beteiligten)
- `payment_details` (PayPal.me, IBAN, Kontoinhaber:in) sieht nur, wer mit der Person in einer Gruppe ist; `device_tokens` (mit Sprache für die Mitteilungen) liest nur die Function `notify`
- `group_events`: der Verlauf. Trigger auf `expenses`, `groups` und `members` schreiben jede Änderung mit Vorher/Nachher, Person und Zeit in dieselbe Transaktion; ein weiterer Trigger verbietet Ändern und Löschen (außer zusammen mit der Gruppe). Jeden neuen Eintrag übergibt die Datenbank über `pg_net` an die Edge Function `notify` (mit gemeinsamem Secret), die die Mitteilungen verschickt. So kann keine App eine Änderung durchführen, ohne dass die anderen davon erfahren
- `reminders`: Erinnerungen aus „Ausgleichen“. Geschrieben nur über `remind` (nur wer Geld bekommt, an wen schuldet, höchstens bis zum offenen Betrag, einmal in 20 Stunden pro Person; Einträge älter als 7 Tage werden dabei gelöscht). Keine Leserechte; jeder neue Eintrag geht an `notify`, das nur die erinnerte Person benachrichtigt, mit Link auf „Ausgleichen“
- `chat_messages` und `chat_states`: der Chat. Geschrieben wird nur über `send_message` (Id von der App, damit ein Wiederholen nichts doppelt), `delete_message` (nur eigene, hinterlässt einen Platzhalter), `mark_chat_read` und `set_chat_muted`. Den Zähler für Ungelesenes liefert `my_groups`. Jede neue Nachricht geht an `notify`, das alle anderen benachrichtigt, die den Chat nicht stumm geschaltet haben. Konto löschen löscht die eigenen Nachrichten
- Lesen begrenzt Row Level Security (eigene Gruppen, deren Personen und Ausgaben), Schreiben geht nur über SQL-Funktionen wie `create_group`, `join_group`, `save_expense`, `delete_my_account`. Sie laufen mit Rechten des Besitzers und prüfen selbst, wer aufruft; Fehler kommen mit einem Hinweis (z. B. `not_member`) in der App an. Hilfsfunktionen liegen im Schema `private`, das nicht über die API erreichbar ist
- `my_groups()` liefert alle Gruppen mit Personen und Ausgaben als ein JSON-Dokument. Tabellenabfragen schneidet Supabase nach 1000 Zeilen ab, und ein Saldo über nur einen Teil der Ausgaben wäre unbemerkt falsch
- Live-Updates kommen aus `groups`, `group_events`, `chat_messages`, `chat_states` und `payment_details`; Änderungen an Ausgaben und Personen stehen immer auch in `group_events`
- Neue Tabellen und Funktionen sind zunächst für niemanden erreichbar und brauchen in ihrer Migration RLS und ein `grant`; `supabase/tests/12_access_test.sql` prüft das
- Gerechnet wird in der App (`Ledger.swift`), damit alle Geräte dasselbe Ergebnis zeigen. Eine Android-App muss `Split.equal` und `Split.weighted` genauso umsetzen: Cent-Reste zuerst an die zahlende Person, dann nach der UUID in Großbuchstaben sortiert (bei Anteilen zuerst nach dem größten Rest).

## Datenschutz

Anmeldung mit Apple, Daten bei Supabase in Frankfurt, keine Werbung und kein Tracking. Eine Gruppe sehen nur ihre Mitglieder. Siehe [docs/datenschutz.md](docs/datenschutz.md).
