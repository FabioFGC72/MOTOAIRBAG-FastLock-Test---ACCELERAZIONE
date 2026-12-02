# TEST ACCELERAZIONE DI FASTLOCK — Android 1.0

Applicazione Android **separata** dall'app FastLock velocità (applicationId `com.motoairbag.fastlockaccelerazione`).

## Procedura
1. Collega il sensore **MUSE 221e** tramite Bluetooth e calibralo con la fune ferma e asse Y allineato alla fune.
2. Premi **INIZIO TEST**, inserendo eventualmente identificativo e sensibilità Fast Lock.
3. Per ogni prova premi **PRONTO AL RILASCIO**, poi lascia cadere il peso con la corsa libera che desideri. L'altezza non si registra.
4. La app cerca il **primo impulso** sulla fune e ne registra il massimo valore assoluto compensato rispetto alla lettura a riposo, in g; i rimbalzi successivi sono ignorati.
5. Premi **CONFERMA BLOCCO** se il dente è scattato, altrimenti **NO BLOCCO**. NO BLOCCO scarta integralmente la prova dal riepilogo, dal grafico e dal CSV riepilogativo.
6. Premi **STOP** per minima, massima, media, grafico e salvataggio CSV.

## Dettagli tecnici / limiti
- I valori sono picchi **accelerometrici misurati** della prima escursione rispetto all'offset a riposo, non una accelerazione teorica calcolata dall'altezza.
- Il MUSE nominalmente acquisisce a 200 Hz; impulsi di durata inferiore a circa 5 ms possono non essere campionati al massimo, quindi la misura puo' sottostimare il picco reale.
- Il primo evento sopra `max(0.08 g, 5 sigma_calibrazione)` attiva l'acquisizione; picco assoluto della **prima escursione di segno coerente**; congelamento alla prima inversione significativa di segno, dopo tre campioni di riduzione o massimo 150 ms. Soglie sperimentali, da validare con una traccia reale.
- La conferma dell'operatore certifica l'intervento meccanico, non garantisce di aver campionato il picco reale. Se non acquisito, viene segnato N.D. e non entra in minimo/massimo/media.
- La diagnostica comprende anche prove NO BLOCCO, esplicitamente marcate, per consentire il debug; il CSV riepilogativo contiene soltanto blocchi confermati.
- Tempi in CSV diagnostico nominali (200 Hz), non timestamp hardware certificati.

## GitHub
Carica tutto il contenuto dello ZIP in un **nuovo repository** GitHub, ad esempio `FastLock-Test-Accelerazione` (oppure caricalo in un'altra cartella/progetto distinto). In Actions viene prodotto l'artefatto `FASTLOCK-ACCELERAZIONE-APK` contenente l'APK Android.

Non sovrascrivere il progetto velocità: le due app possono essere installate sullo stesso telefono grazie a package ID differenti.

Il progetto deve essere compilato da GitHub Actions e validato sul banco reale, prima di usare i risultati come misure certificate.
