# UnPedsApp (unofficial)

App Android **non ufficiale** per il forum [peds.to](https://peds.to/), pensata per la privacy.
Non è affiliata in alcun modo con peds.to.

*Unofficial, privacy-first Android client for the peds.to forum. Not affiliated with peds.to.*

## Cosa fa

- **Tor integrato**: tutto il traffico verso il forum passa dalla rete Tor, senza installare Orbot.
  Il sito e chi gestisce la tua rete non vedono il tuo indirizzo IP.
  Se Tor non è collegato l'app non carica nulla: non esiste un collegamento diretto di riserva.
- **Nessun tracciamento**: nessun servizio Google, nessuna statistica d'uso, telemetria del WebView
  e Safe Browsing disattivati, tracker e pubblicità bloccati, WebRTC disattivato.
  User-Agent generico e nessuna intestazione che riveli il nome dell'app.
- **Foto pulite**: prima del caricamento le immagini vengono ricopiate senza dati EXIF
  (posizione GPS, modello del telefono, data) e con un nome di file casuale.
- **Blocco dell'app** con impronta, volto o PIN del telefono; screenshot bloccati e
  contenuto nascosto nelle app recenti; tastiera in modalità senza apprendimento.
- **Notifiche** di risposte, menzioni e messaggi privati, controllate tramite Tor a intervalli
  regolari (nessuna notifica push di Google). Sulla schermata di blocco compare solo un testo generico.
- **Icona selezionabile**, compresa una discreta ("Note").
- Nessun backup dei dati su cloud. Opzione per cancellare tutto alla chiusura.

## Limiti

- Tor nasconde l'indirizzo IP, non l'identità: se l'account usa un'email reale o se scrivi dati
  personali, l'anonimato non c'è. Usa un'email dedicata.
- Un'app basata su WebView è più riconoscibile di Tor Browser. Per la massima protezione usa Tor Browser.
- Alcune reti bloccano Tor; in quel caso prova un'altra connessione.

## Installazione

Scarica l'APK dalla sezione **Releases** (oppure dagli artifact della scheda **Actions**) e installalo.
Requisiti: Android 8.0 o successivo.

## Compilazione

L'APK viene compilato da GitHub Actions a ogni modifica. Per firmare le versioni di rilascio
con una chiave stabile, imposta nei *secrets* del repository:
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Senza questi valori l'APK viene firmato con una chiave temporanea.

Tor è fornito dalla libreria [tor-android](https://github.com/guardianproject/tor-android) del Guardian Project.
