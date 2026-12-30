# Fire TV Stick 3rd Gen (sheldonp) — LineageOS 18.1 fixes

**[English](#english) · [Italiano](#italiano)** · Web: <https://lukelefox.github.io/firetv-sheldon-lineage-fixes/>

Fixes for a Fire TV Stick 3rd Gen running LineageOS 18.1:

> Correction, 2026-12-23: earlier versions of this page called the test device a
> Stick Lite. It is a **Fire TV Stick 3rd Gen (sheldonp)**. The ROM is called
> `sheldon` on both models. Nothing here has been tested on a Lite.

| | what | folder | download |
|---|---|---|---|
| 1 | the remote **reconnects after a reboot** | [`remote-fix/`](remote-fix/) | [latest](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/latest) (TWRP zips) |
| 2 | the remote **controls the TV** (power, volume, mute) over IR, as on FireOS, and its **app buttons** open the apps you choose | [`tv-ir/`](tv-ir/) | [latest](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/latest) (APK) |
| 3 | **adb lockdown**: no adb over the network, only authorized PCs | [`adb-lockdown/`](adb-lockdown/) | [latest](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/latest) (TWRP zips) |

---

## English

### 1. Remote reconnect fix

On an unlocked **Fire TV Stick 3rd Gen (sheldonp)** running **LineageOS 18.1**, the
Amazon Bluetooth remote (tested with model **P4C6EN**) pairs fine, works for a
few minutes, and then never reconnects after a reboot. This fix solves it
with a 6-byte patch to the Bluetooth stack (`/system/lib/libbluetooth.so`),
applied in place by a TWRP-flashable zip.

> Status 2026-12-21: **works.** After the fix the remote reconnects by itself
> on every reboot, usually within seconds. No Bluetooth crashes.

#### Why the remote stops working

Android uses an LE **Resolvable Private Address (RPA)** for Bluetooth LE: a
random address that changes at every reboot and about every 15 minutes. A
correct peripheral stores the host's IRK at pairing and resolves any new RPA.
The Amazon remote does not: it only accepts reconnections from the exact
address it saw while pairing. After the address changes, every connection
attempt from the Fire TV ends with HCI error `0x3E` (*Connection Failed to be
Established*), hundreds of times in a row, while the remote keeps advertising.
The btsnoop captures show it clearly: same remote, same keys, only the Fire
TV's own address is different.

FireOS does not use LE privacy, so the remote never has this problem there.

#### What the patch does

The fix makes the stack always use the Fire TV's **public** Bluetooth address,
which never changes. Two spots in `libbluetooth.so` need changing:

| vaddr | before | after | where |
|---|---|---|---|
| `0x1d88a0` | `cbz r4, …` (`2c b3`) | `b …` (`25 e0`) | `BTM_BleConfigPrivacy()`: always take the "privacy off" branch → own address type PUBLIC |
| `0x1d727e` | `orr.w r0, r8, #2` (`48 f0 02 00`) | `mov.w r0, r8` (`4f ea 08 00`) | `btm_ble_start_auto_conn()`: do not set `BLE_ADDR_TYPE_ID_BIT` |

The first patch alone is **not** enough. After a reboot the resolving list is
loaded into the controller, and the background-connection code adds bit `0x02`
to the own address type. That tells the controller to generate an RPA from the
local IRK, and the remote rejects it again.

#### Requirements

- Fire TV Stick 3rd Gen **sheldonp**, unlocked (kamakiri / amonet) with **TWRP**
- **exactly** `lineage-18.1-20220925-UNOFFICIAL-sheldon`. Both zips check the
  SHA-256 of `libbluetooth.so` and refuse to touch anything else:
  - original: `35f1c9e865236a488575929dae4f2f3236ab17e51c4a8f392619e662b656f0d5`
  - patched: `6dcb1779d6dc3bfbc2d193984063b443281e23489bfee783e7cc19ace3f8fd27`
- USB adb (or a keyboard) to get into TWRP: the remote does not work yet

#### Install

1. Download `sheldon-remote-fix-install.zip` from
   [Releases](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/latest).
2. Reboot into TWRP (`adb reboot recovery`) and flash it:
   ```bash
   adb push sheldon-remote-fix-install.zip /tmp/
   adb shell twrp install /tmp/sheldon-remote-fix-install.zip
   adb reboot
   ```
   The zip verifies the original file, builds the patched copy in `/tmp`,
   checks its SHA-256, saves `libbluetooth.so.orig` and only then writes it.
   Flashing it twice does nothing.
3. **Pair the remote again.** It must learn the public address:
   - on the Fire TV, remove the remote from the paired devices if it is there;
   - reset the remote: hold **Left + Menu + Back** for 12 s, release, wait
     5 s, take the batteries out for about a minute and put them back;
   - open *Settings → Remotes & accessories → Add accessory* (or
     `adb shell am start -n com.android.tv.settings/.accessories.AddAccessoryActivity`)
     and hold **Home** on the remote until it pairs. If the first try fails, try again.
4. Reboot and press a key: the remote reconnects by itself.

#### Uninstall

Flash `sheldon-remote-fix-uninstall.zip` in TWRP: it puts back
`libbluetooth.so.orig`. Reinstalling the ROM also removes the patch.

#### Patch a copy on a PC

```bash
adb pull /system/lib/libbluetooth.so
python3 remote-fix/tools/patch_privacy.py libbluetooth.so libbluetooth.so.patched
```

#### Notes and warnings

- **Do not use Magisk on this ROM** to do this. Magisk 31.1 installed fine
  from TWRP but the device then bootlooped, without even reaching adb. Recovery
  took kamakiri's `boot-recovery.sh` and reflashing the stock `boot.img`.
  The patch here touches only `/system`, never `boot`, so it cannot cause a
  bootloop: in the worst case Bluetooth fails and Android still boots.
- **LineageOS 20** (GD stack in the `com.android.btservices` APEX) has the
  same problem. Setting `bluetooth.core.gap.le.privacy.enabled=false` there
  made the Bluetooth stack crash-loop on this controller. LOS 20 is not covered.
- Other 18.1 builds need the same two changes at different addresses. In the
  disassembly look for the function that logs `BTM_BleConfigPrivacy` and for
  the `orr #2` before the call that builds `LE Extended Create Connection`
  (`0x2043`).
- The public address is fixed, so nearby devices can tell it is the same
  Fire TV. For a TV stick that is a reasonable trade-off.

#### Tested on

Fire TV Stick 3rd Gen (sheldonp), TWRP 3.6.1_9-0 (amonet), LineageOS
18.1-20220925-UNOFFICIAL-sheldon, Amazon remote P4C6EN: patch through the zip,
install, uninstall and reinstall, five reboots with automatic reconnection.

### 2. TV IR Control: power, volume and mute on the TV

On FireOS the Amazon remote turns the TV on and off and changes its volume
with its **IR emitter**. FireOS downloads the TV's IR codes from Amazon and
loads them into the remote. LineageOS has none of that, so those keys do
nothing. The remote still has the emitter and a Bluetooth LE service
(`fe151500-…`) that stores an IR table: **TV IR Control** writes it.

After saving, the remote sends Power, Volume +/− and Mute to the TV by itself,
over IR. Those keys no longer reach Android.

#### Use

1. Install the APK from [Releases](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/latest)
   (`adb install tv-ir-control.apk`) and open **TV IR Control**. The remote
   must be paired (on 18.1 you need fix 1 so that it stays paired).
2. The home screen shows the **TV profile on the remote** and three choices:
   - **Guided setup (recommended)**: pick the brand, then point the remote at
     the TV. For each code the app sends Vol +, Vol − and Mute one at a time
     and asks whether the TV reacted; a "no" moves to the next code. When they
     all work it saves the code, then asks you to press the remote's real
     **Power** key (switching the TV off puts the Fire TV in standby, so the
     code is saved first; press Power again to turn the TV back on).
   - **Manual setup**: browse the codes of a brand, test Vol +, Vol − and
     Power yourself and save the one you want.
   - **Clear the TV profile**: Power, volume and mute stop controlling the TV
     and go back to the Fire TV. The remote stays paired with the Fire TV.
3. **Log** (top right) opens the live log of what the app sends to the
   remote and what it answers.

Testing never changes the remote; only saving and clearing do. The app
follows the system language: English, Italian, German, French and Spanish.

#### App buttons (since 1.2)

The Netflix, Prime Video, Disney+ and Amazon Music buttons do nothing on
LineageOS. **App buttons**, on the home screen, lets you choose the app each
one opens:

1. open **App buttons** and turn on **TV IR Control: app buttons** in the
   accessibility settings, which the screen opens for you;
2. go back, press an app button on the remote and pick the app.

It uses an accessibility service because that is how Android lets an app
receive these keys while another app is open. The service only acts on keys
that Android does not know, and does not ask for access to the screen's
content. It runs in its own process, which used 5 to 7 MB at rest. A long press
cannot be told from a short one: the remote sends press and release together.

#### Database

The app ships with **387 TV codes from 118 brands**, taken from the `TVs`
folder of [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) (CC0).
**Update database** downloads the latest version: a
[GitHub Action](.github/workflows/tv-ir-catalog.yml) rebuilds it every week
from Flipper-IRDB and publishes it in the
[`tv-ir-catalog`](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/tag/tv-ir-catalog)
release. If the download fails, the app keeps the database it has.

[`tools/build_catalog.py`](tv-ir/tools/build_catalog.py) turns each `.ir` file
into raw timings using the same rules as the Flipper Zero encoders: NEC,
NECext, NEC42, Samsung32, RC5, RC5X, RC6, SIRC (12/15/20 bit), Kaseikyo, RCA,
Pioneer and raw signals. A file needs at least two of Power, Vol+, Vol−, Mute,
one of them Power or Vol+.

#### How it works

The remote's keymap service has three characteristics: `CONTROL` (`…1502`),
`MAPPING` (`…1501`) and `BLAST` (`…1503`).

- **Table**: one byte with the number of keys, then one row per key, then the
  SHA-256 of all that. A row is the key's scan id (Power 2, Vol+ 6, Vol− 9,
  Mute 18), the number of actions, their length and the IR action: a text
  header `f[freq]c[duty]l[count][0]r[0]d[delay]t[0]`, a zero byte and the
  timings in 10 µs units (16-bit little-endian, starting with a mark).
- **Save**: `CONTROL ← 02 01 <uuid> 00 00 <length>`, the table on `MAPPING`
  in 200-byte chunks, read `MAPPING` (`02` = accepted), then
  `CONTROL ← 01 <uuid> 00` to make it the active table.
- **Test**: the same announcement with a random uuid, one row on `BLAST`,
  `CONTROL ← 05`, then read `BLAST` until it returns `02`. Some third-party
  remotes only return an empty value: since 1.3 the app asks whether the TV
  reacted anyway, instead of stopping with "no answer".
- Reading `CONTROL` returns `8n` followed by the uuids of the `n` tables the
  remote keeps, the active one first (`00` if none).
- **Clear**: the remote refuses a table with no rows (status `03`), so the app
  saves and activates a table with one placeholder row on scan id 0, which no
  key uses. Keys without a row stay normal Bluetooth keys.

The protocol was worked out by
[ftv-ir-manager](https://github.com/NullString1/ftv-ir-manager) by NullString1:
thanks! This app is a separate implementation and contains none of its code.

#### Debug tool

For low-level checks (reading the remote's inventory, pushing raw tables,
sending single blasts with a verbose log) you can also install
**FTV IR Manager**, the app by NullString1 that first documented this
protocol. Get the APK from its own release page:
[ftv-ir-manager v1.1.1](https://github.com/NullString1/ftv-ir-manager/releases/tag/v1.1.1).
It is not part of this repository and is not needed to use TV IR Control.

#### Build

```bash
cd tv-ir
R8_JAR=/path/to/r8.jar KEYSTORE=/path/to/debug.keystore ./build-apk.sh   # → dist/tv-ir-control.apk
javac -d build/test app/src/dev/lukelefox/remoteir/IrTable.java test/IrTableTest.java && java -cp build/test IrTableTest
```

No Gradle: `aapt`, `javac`, D8 (from `r8.jar`), `zipalign` and `apksigner`.

#### Tested on

Fire TV Stick 3rd Gen (sheldonp), LineageOS 18.1-20220925, Amazon remote P4C6EN,
LG 22LD358-ZA TV: test, save, then Power, Volume and Mute from the remote.

**Version 1.2** was tested only on **LineageOS 22.2**, on the same device: it
was installed over 1.1 and kept the TV profile, and the four app buttons work,
also after a reboot. It has not been tried on LineageOS 18.1.

**Version 1.3** (pre-release) has only been checked with tests on a PC, not yet
on a Fire TV or with a remote that does not confirm the test.

### 3. adb lockdown

The ROM (lineage-18.1-20220925-UNOFFICIAL-sheldon) opens **adb over the
network on port 5555 at every boot, with no authorization**
(`ro.adb.secure=0`): anyone on the same Wi-Fi can get a shell on the
Fire TV, install apps and read data. Turning it off in the settings does
not last, because the device tree writes `service.adb.tcp.port=5555` into
`/vendor/build.prop` and `/system/build.prop`.

This TWRP zip:
- comments out `service.adb.tcp.port=5555` in both files: adb stays on USB only;
- sets `ro.adb.secure=1`: a new PC must be allowed on the TV
  (*Allow USB debugging?*). It does so only if it finds a PC key, so the
  PC you flash from is never locked out.

#### Install

Reboot into TWRP and flash it, pushing your PC's adb key first:
```bash
adb reboot recovery
adb push ~/.android/adbkey.pub /tmp/adb_keys
adb push sheldon-adb-lockdown-install.zip /tmp/
adb shell twrp install /tmp/sheldon-adb-lockdown-install.zip
adb reboot
```
On Windows the key is `%USERPROFILE%\.android\adbkey.pub`. Without
`/tmp/adb_keys` (and with no key already authorized) the zip only closes
network adb and leaves authorization as it was. Like the remote fix, it
checks the SHA-256 of each file, keeps `build.prop.orig` and verifies what
it wrote; flashing it twice does nothing.

Check after the reboot: `adb shell getprop service.adb.tcp.port` is empty
and `adb shell getprop ro.adb.secure` is `1`.

#### Uninstall

Flash `sheldon-adb-lockdown-uninstall.zip` in TWRP: it puts back both
`build.prop.orig`. The authorized keys stay in `/data/misc/adb/adb_keys`.

#### What it does not fix

The other limits of this build stay: security patches from September 2022,
vendor from 2018, kernel 4.4, SELinux permissive, `/data` not encrypted,
userdebug build with test keys. Use the stick with streaming accounts and
a dedicated Google account, not with your main one.

### Credits and license

Code in this repository: MIT. It does not ship any LineageOS or Amazon file.
TV codes: Flipper-IRDB, CC0. Thanks to the kamakiri/amonet authors, the
LineageOS sheldon builders, the AOSP Bluetooth stack (Apache 2.0),
ftv-ir-manager and the Flipper-IRDB contributors. Not affiliated with or
endorsed by Amazon. Use at your own risk.

---

## Italiano

### 1. Fix della riconnessione del telecomando

> Correzione, 2026-12-23: le versioni precedenti di questa pagina indicavano una
> Stick Lite. Il dispositivo di prova è una **Fire TV Stick 3ª gen (sheldonp)**.
> La ROM si chiama `sheldon` su entrambi i modelli. Nulla è stato provato su una Lite.

Su una **Fire TV Stick 3rd Gen (sheldonp)** sbloccata con **LineageOS 18.1**, il
telecomando Bluetooth Amazon (provato con il modello **P4C6EN**) si accoppia,
funziona per qualche minuto e poi, dopo un riavvio, non si riconnette più.
Questa parte lo risolve con una patch di 6 byte allo stack Bluetooth
(`/system/lib/libbluetooth.so`), applicata sul posto da uno zip flashabile da TWRP.

> Stato 21/12/2026: **funziona.** Con la patch il telecomando si riconnette da
> solo a ogni riavvio, di solito in pochi secondi. Nessun crash del Bluetooth.

#### Perché il telecomando smette di funzionare

Android usa per il Bluetooth LE un **indirizzo privato risolvibile (RPA)**: un
indirizzo casuale che cambia a ogni riavvio e circa ogni 15 minuti. Una
periferica corretta salva l'IRK dell'host al pairing e riconosce i nuovi
indirizzi. Il telecomando Amazon no: accetta riconnessioni solo dall'indirizzo
esatto visto al pairing. Quando l'indirizzo cambia, ogni tentativo della
Fire TV finisce con l'errore HCI `0x3E` (*Connection Failed to be
Established*), centinaia di volte di fila, mentre il telecomando continua a
farsi vedere. Le catture btsnoop lo mostrano chiaramente: stesso telecomando,
stesse chiavi, cambia solo l'indirizzo della Fire TV.

FireOS non usa la privacy LE, quindi lì il problema non si presenta.

#### Cosa fa la patch

La patch fa usare sempre allo stack l'indirizzo Bluetooth **pubblico** della
Fire TV, che non cambia mai. Servono due modifiche in `libbluetooth.so`:

| vaddr | prima | dopo | dove |
|---|---|---|---|
| `0x1d88a0` | `cbz r4, …` (`2c b3`) | `b …` (`25 e0`) | `BTM_BleConfigPrivacy()`: sempre il ramo "privacy disattivata" → indirizzo PUBLIC |
| `0x1d727e` | `orr.w r0, r8, #2` (`48 f0 02 00`) | `mov.w r0, r8` (`4f ea 08 00`) | `btm_ble_start_auto_conn()`: niente `BLE_ADDR_TYPE_ID_BIT` |

La prima patch da sola **non basta**. Dopo il riavvio la resolving list viene
caricata nel controller e il codice delle connessioni in background aggiunge il
bit `0x02` al tipo di indirizzo. Con quel bit è il chip a generare un RPA con
l'IRK locale, e il telecomando lo rifiuta di nuovo.

#### Requisiti

- Fire TV Stick 3rd Gen **sheldonp**, sbloccata (kamakiri / amonet) con **TWRP**
- **esattamente** `lineage-18.1-20220925-UNOFFICIAL-sheldon`. Entrambi gli zip
  controllano lo SHA-256 di `libbluetooth.so` e non toccano nient'altro:
  - originale: `35f1c9e865236a488575929dae4f2f3236ab17e51c4a8f392619e662b656f0d5`
  - patchata: `6dcb1779d6dc3bfbc2d193984063b443281e23489bfee783e7cc19ace3f8fd27`
- adb via USB (o una tastiera) per entrare in TWRP: il telecomando ancora non va

#### Installazione

1. Scarica `sheldon-remote-fix-install.zip` dalle
   [Release](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/latest).
2. Riavvia in TWRP (`adb reboot recovery`) e flashalo:
   ```bash
   adb push sheldon-remote-fix-install.zip /tmp/
   adb shell twrp install /tmp/sheldon-remote-fix-install.zip
   adb reboot
   ```
   Lo zip verifica il file originale, prepara la copia patchata in `/tmp`, ne
   controlla lo SHA-256, salva `libbluetooth.so.orig` e solo allora la scrive.
   Flasharlo due volte non fa nulla.
3. **Rifai il pairing del telecomando**, che deve imparare l'indirizzo pubblico:
   - sulla Fire TV togli il telecomando dai dispositivi associati, se c'è;
   - resetta il telecomando: tieni premuti **Sinistra + Menu + Indietro** per
     12 s, rilascia, aspetta 5 s, togli le batterie per circa un minuto e rimettile;
   - apri *Impostazioni → Telecomandi e accessori → Aggiungi accessorio* (oppure
     `adb shell am start -n com.android.tv.settings/.accessories.AddAccessoryActivity`)
     e tieni premuto **Home** sul telecomando finché si associa. Se il primo
     tentativo fallisce, riprova.
4. Riavvia e premi un tasto: il telecomando si riconnette da solo.

#### Disinstallazione

Flasha `sheldon-remote-fix-uninstall.zip` in TWRP: rimette
`libbluetooth.so.orig`. Anche reinstallare la ROM toglie la patch.

#### Patchare una copia sul PC

```bash
adb pull /system/lib/libbluetooth.so
python3 remote-fix/tools/patch_privacy.py libbluetooth.so libbluetooth.so.patched
```

#### Note e avvertenze

- **Non usare Magisk su questa ROM** per farlo. Magisk 31.1 si installa da
  TWRP, ma poi il dispositivo va in bootloop senza arrivare nemmeno ad adb. Per
  recuperarlo sono serviti `boot-recovery.sh` di kamakiri e il `boot.img`
  originale. La patch qui tocca solo `/system`, mai `boot`, quindi non può
  causare un bootloop: nel caso peggiore il Bluetooth non parte, ma Android sì.
- **LineageOS 20** (stack GD nell'APEX `com.android.btservices`) ha lo stesso
  problema. Lì impostare `bluetooth.core.gap.le.privacy.enabled=false` manda
  lo stack Bluetooth in crash continuo con questo controller. LOS 20 non è coperto.
- Altre build 18.1 richiedono le stesse due modifiche a indirizzi diversi.
  Nel disassemblato cerca la funzione che logga `BTM_BleConfigPrivacy` e
  l'`orr #2` prima della chiamata che costruisce `LE Extended Create
  Connection` (`0x2043`).
- L'indirizzo pubblico è fisso, quindi i dispositivi vicini possono
  riconoscere che è sempre la stessa Fire TV. Per una chiavetta TV è un
  compromesso ragionevole.

#### Testato su

Fire TV Stick 3rd Gen (sheldonp), TWRP 3.6.1_9-0 (amonet), LineageOS
18.1-20220925-UNOFFICIAL-sheldon, telecomando Amazon P4C6EN: patch tramite zip,
installazione, disinstallazione e reinstallazione, cinque riavvii con
riconnessione automatica.

### 2. TV IR Control: accensione, volume e muto della TV

Su FireOS il telecomando Amazon accende e spegne la TV e ne cambia il volume
con il suo **emettitore IR**. FireOS scarica da Amazon i codici IR della TV e
li carica nel telecomando. LineageOS non ha niente di tutto questo, quindi
quei tasti non fanno nulla. Il telecomando però ha ancora l'emettitore e un
servizio Bluetooth LE (`fe151500-…`) che conserva una tabella IR:
**TV IR Control** la scrive.

Dopo il salvataggio il telecomando manda da solo, via IR, Power, Volume +/− e
Muto alla TV. Quei tasti non arrivano più ad Android.

#### Uso

1. Installa l'APK dalle [Release](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/latest)
   (`adb install tv-ir-control.apk`) e apri **TV IR Control**. Il telecomando
   deve essere associato (sulla 18.1 serve il fix 1 perché resti associato).
2. La home mostra il **profilo TV sul telecomando** e tre scelte:
   - **Setup guidato (consigliato)**: scegli la marca e punta il telecomando
     verso la TV. Per ogni codice l'app invia Vol +, Vol − e Muto uno alla
     volta e chiede se la TV ha reagito; un "no" passa al codice successivo.
     Se funzionano tutti salva il codice, poi ti chiede di premere il vero
     tasto **Power** del telecomando (spegnere la TV manda la Fire TV in
     standby, quindi il codice viene salvato prima; premi di nuovo Power per
     riaccendere la TV).
   - **Setup manuale**: sfoglia i codici di una marca, prova da solo Vol +,
     Vol − e Power e salva quello che vuoi.
   - **Pulisci profilo TV**: Power, volume e muto smettono di comandare la TV
     e tornano alla Fire TV. Il telecomando resta associato alla Fire TV.
3. **Log** (in alto a destra) apre il log in tempo reale di cosa l'app manda
   al telecomando e di cosa risponde.

Le prove non modificano mai il telecomando; solo il salvataggio e la pulizia.
L'app segue la lingua di sistema: inglese, italiano, tedesco, francese e
spagnolo.

#### Tasti rapidi (dalla 1.2)

I tasti Netflix, Prime Video, Disney+ e Amazon Music non fanno nulla su
LineageOS. **Tasti rapidi**, nella home, permette di scegliere l'app che apre
ognuno:

1. apri **Tasti rapidi** e accendi **TV IR Control: tasti rapidi** nelle
   impostazioni di accessibilità, che la schermata apre per te;
2. torna indietro, premi un tasto rapido del telecomando e scegli l'app.

Usa un servizio di accessibilità perché è il modo in cui Android permette a
un'app di ricevere questi tasti mentre ne è aperta un'altra. Il servizio agisce
solo sui tasti che Android non conosce e non chiede l'accesso al contenuto
dello schermo. Gira in un processo a parte, che a riposo ha usato da 5 a 7 MB.
La pressione lunga non si distingue da quella breve: il telecomando manda
pressione e rilascio insieme.

#### Database

L'app contiene **387 codici TV di 118 marche**, presi dalla cartella `TVs` di
[Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) (CC0).
**Aggiorna database** scarica la versione più recente: una
[GitHub Action](.github/workflows/tv-ir-catalog.yml) la ricostruisce ogni
settimana da Flipper-IRDB e la pubblica nella release
[`tv-ir-catalog`](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/tag/tv-ir-catalog).
Se il download fallisce, l'app tiene il database che ha.

[`tools/build_catalog.py`](tv-ir/tools/build_catalog.py) trasforma ogni file
`.ir` in tempi raw con le stesse regole degli encoder del Flipper Zero: NEC,
NECext, NEC42, Samsung32, RC5, RC5X, RC6, SIRC (12/15/20 bit), Kaseikyo, RCA,
Pioneer e segnali raw. Un file deve avere almeno due tra Power, Vol+, Vol−,
Muto, e uno dei due deve essere Power o Vol+.

#### Come funziona

Il servizio keymap del telecomando ha tre caratteristiche: `CONTROL`
(`…1502`), `MAPPING` (`…1501`) e `BLAST` (`…1503`).

- **Tabella**: un byte con il numero di tasti, poi una riga per tasto, poi lo
  SHA-256 di tutto questo. Una riga contiene lo scan id del tasto (Power 2,
  Vol+ 6, Vol− 9, Muto 18), il numero di azioni, la loro lunghezza e l'azione
  IR: un'intestazione testuale `f[freq]c[duty]l[n][0]r[0]d[ritardo]t[0]`, un
  byte zero e i tempi in unità da 10 µs (16 bit little-endian, a partire da
  un impulso).
- **Salvataggio**: `CONTROL ← 02 01 <uuid> 00 00 <lunghezza>`, la tabella su
  `MAPPING` a blocchi da 200 byte, lettura di `MAPPING` (`02` = accettata),
  poi `CONTROL ← 01 <uuid> 00` per renderla la tabella attiva.
- **Prova**: lo stesso annuncio con un uuid casuale, una riga su `BLAST`,
  `CONTROL ← 05`, poi letture di `BLAST` finché risponde `02`. Alcuni
  telecomandi di terze parti danno solo una risposta vuota: dalla 1.3 l'app
  chiede comunque se la TV ha reagito, invece di fermarsi con "no answer".
- Leggere `CONTROL` restituisce `8n` seguito dagli uuid delle `n` tabelle che
  il telecomando conserva, prima quella attiva (`00` se non ce ne sono).
- **Pulizia**: il telecomando rifiuta una tabella senza righe (stato `03`),
  quindi l'app salva e attiva una tabella con una sola riga segnaposto sullo
  scan id 0, che nessun tasto usa. I tasti senza riga restano normali tasti
  Bluetooth.

Il protocollo l'ha ricostruito
[ftv-ir-manager](https://github.com/NullString1/ftv-ir-manager) di
NullString1: grazie! Questa app è un'implementazione separata e non contiene
il suo codice.

#### Strumento di debug

Per controlli a basso livello (leggere l'inventario del telecomando, inviare
tabelle raw, mandare singoli blast con un log dettagliato) puoi installare
anche **FTV IR Manager**, l'app di NullString1 che ha documentato per prima
questo protocollo. Scarica l'APK dalla sua pagina delle release:
[ftv-ir-manager v1.1.1](https://github.com/NullString1/ftv-ir-manager/releases/tag/v1.1.1).
Non fa parte di questo repository e non serve per usare TV IR Control.

#### Compilare

```bash
cd tv-ir
R8_JAR=/percorso/r8.jar KEYSTORE=/percorso/debug.keystore ./build-apk.sh   # → dist/tv-ir-control.apk
javac -d build/test app/src/dev/lukelefox/remoteir/IrTable.java test/IrTableTest.java && java -cp build/test IrTableTest
```

Niente Gradle: `aapt`, `javac`, D8 (da `r8.jar`), `zipalign` e `apksigner`.

#### Testato su

Fire TV Stick 3rd Gen (sheldonp), LineageOS 18.1-20220925, telecomando Amazon
P4C6EN, TV LG 22LD358-ZA: prova, salvataggio, poi Power, Volume e Muto dal
telecomando.

La **versione 1.2** è stata provata solo su **LineageOS 22.2**, sullo stesso
dispositivo: installata sopra la 1.1 ha mantenuto il profilo TV, e i quattro
tasti rapidi funzionano, anche dopo un riavvio. Non è stata provata su
LineageOS 18.1.

La **versione 1.3** (pre-release) è stata controllata solo con test sul PC, non
ancora su una Fire TV né con un telecomando che non conferma la prova.

### 3. Blocco di adb

La ROM (lineage-18.1-20220925-UNOFFICIAL-sheldon) apre **adb in rete sulla
porta 5555 a ogni avvio, senza autorizzazione** (`ro.adb.secure=0`):
chiunque sia sulla stessa Wi-Fi può aprire una shell sulla Fire TV,
installare app e leggere i dati. Spegnerlo dalle impostazioni non basta,
perché il device tree scrive `service.adb.tcp.port=5555` in
`/vendor/build.prop` e `/system/build.prop`.

Questo zip TWRP:
- commenta `service.adb.tcp.port=5555` in entrambi i file: adb resta solo via USB;
- imposta `ro.adb.secure=1`: un PC nuovo va autorizzato sulla TV
  (*Consentire il debug USB?*). Lo fa solo se trova una chiave del PC,
  così il PC da cui flashi non resta mai chiuso fuori.

#### Installazione

Riavvia in TWRP e flashalo, caricando prima la chiave adb del tuo PC:
```bash
adb reboot recovery
adb push ~/.android/adbkey.pub /tmp/adb_keys
adb push sheldon-adb-lockdown-install.zip /tmp/
adb shell twrp install /tmp/sheldon-adb-lockdown-install.zip
adb reboot
```
Su Windows la chiave è `%USERPROFILE%\.android\adbkey.pub`. Senza
`/tmp/adb_keys` (e senza chiavi già autorizzate) lo zip chiude solo adb
di rete e lascia l'autorizzazione com'era. Come il fix del telecomando,
controlla lo SHA-256 di ogni file, conserva `build.prop.orig` e verifica
quello che ha scritto; flasharlo due volte non fa nulla.

Verifica dopo il riavvio: `adb shell getprop service.adb.tcp.port` è vuoto
e `adb shell getprop ro.adb.secure` è `1`.

#### Disinstallazione

Flasha `sheldon-adb-lockdown-uninstall.zip` in TWRP: rimette entrambi i
`build.prop.orig`. Le chiavi autorizzate restano in `/data/misc/adb/adb_keys`.

#### Cosa non risolve

Restano gli altri limiti di questa build: patch di sicurezza di settembre
2022, vendor del 2018, kernel 4.4, SELinux permissive, `/data` non cifrata,
build userdebug con chiavi di test. Usa la chiavetta con account di
streaming e un account Google dedicato, non con quello principale.

### Crediti e licenza

Il codice di questo repository è MIT. Non contiene file di LineageOS né di
Amazon. Codici TV: Flipper-IRDB, CC0. Grazie agli autori di kamakiri/amonet, a
chi ha compilato LineageOS per sheldon, allo stack Bluetooth AOSP (Apache
2.0), a ftv-ir-manager e ai contributori di Flipper-IRDB. Non affiliato né
approvato da Amazon. Uso a tuo rischio.
