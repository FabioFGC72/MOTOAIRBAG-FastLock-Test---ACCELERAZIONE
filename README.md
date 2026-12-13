# TEST ACCELERAZIONE DI FASTLOCK — Android 1.1

App Android **separata** dall'app FastLock velocità (package `com.motoairbag.fastlockaccelerazione`). Usa il MUSE 221e via BLE e l'asse Y del sensore lungo la fune. Icona in negativo rispetto all'app velocità.

## Procedura
1. Collega il MUSE via Bluetooth; calibra da fermo nella posizione di prova.
2. Inserisci (facoltativo) identificativo / sensibilità Fast Lock e peso, quindi premi **INIZIO TEST**.
3. Per ogni prova premi **PRONTO AL RILASCIO**, poi rilascia il peso. Puoi cambiare liberamente l'altezza di caduta: **non** devi inserirla nell'app.
4. Il MUSE cattura il picco del **primo impulso** della fune (g), separandolo dalle escursioni successive e dai rimbalzi.
5. L'operatore sceglie **CONFERMA BLOCCO** o **NO BLOCCO**. **Entrambi gli esiti e i valori vengono registrati**.
6. Ripeti riducendo la caduta libera per cercare il limite di intervento.
7. Con **STOP / FINE SESSIONE** ottieni: minimo, massimo, media dei soli BLOCCHI; **accelerazione minima con BLOCCO** e **accelerazione massima senza BLOCCO**; grafico con verde=BLOCCO e rosso=NO BLOCCO.
8. **ESPORTA CSV** conserva tutte le prove con numero, accelerazione ed esito. **ESPORTA TRACCIATO DIAGNOSTICO** conserva il campionamento per l'analisi sperimentale.

**N.D.** significa che il primo impulso non è stato misurato correttamente: l'esito dell'operatore viene comunque conservato, ma non viene inventato alcun valore.

## Interpretazione della soglia
La minima accelerazione dei blocchi confermati è il **minimo valore misurato che ha causato un blocco**, non necessariamente la soglia fisica esatta. La massima accelerazione senza blocco è un riferimento per circoscrivere la regione di intervento. Se questi valori si sovrappongono, il report lo segnala: ripetere le prove vicino alla soglia con condizioni controllate.

## Limiti tecnici
- I picchi sono **accelerazioni specifiche sull'asse Y rispetto al valore a riposo**, espresse in g; non viene misurata direttamente l'accelerazione interna del meccanismo Fast Lock.
- Il MUSE nominalmente campiona a **200 Hz**, quindi gli impulsi più brevi di circa 5 ms possono non essere catturati al massimo: il picco reale potrebbe essere sottostimato.
- Rilevamento primo impulso: soglia adattativa `max(0.08 g, 5 sigma_calibrazione)`; picco assoluto della **prima escursione di segno coerente**; congelamento alla prima inversione significativa di segno, dopo tre campioni di riduzione o massimo 150 ms. Soglie sperimentali da validare sul banco.
- CSV diagnostico con tempo **nominale** 200 Hz, non timestamp hardware certificati.

## GitHub
Carica tutti i file e le cartelle di questo ZIP nel repository dell'app accelerazione:
`https://github.com/FabioFGC72/MOTOAIRBAG-FastLock-Test---ACCELERAZIONE`

Il workflow `.github/workflows/android.yml` compila l'APK; da **Actions → Artifacts** scarica `FASTLOCK-ACCELERAZIONE-APK`.

L'app velocità (5.6) rimane separata e **non va modificata**. Il codice non è stato collaudato sul MUSE reale in questa sessione.
