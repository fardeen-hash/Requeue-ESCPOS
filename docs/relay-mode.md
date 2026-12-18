# Relay mode: print ReQue kitchen tickets and bills from this phone

In relay mode the phone connects **out** to your ReQue server and prints every kitchen ticket and customer bill
for one branch to the shop's network printers. It is the Android twin of the ReQue Print desktop app. The server
builds the ESC/POS bytes; the phone only sends them to the printer's address on TCP (port 9100 unless the station says otherwise).
The existing Android print service (Bluetooth / `window.print()`) is not touched.

## Sign in

1. Open the app, tap **ReQue server printing**.
2. Server address: `https://reque.cloud` by default. For a local server use `http://<PC LAN IP>:3000`
   (emulator: `http://10.0.2.2:3000`). `http://` is accepted only for localhost / private LAN addresses.
3. Enter the owner's or a manager's ReQue email or phone and password, tap **Sign in**.
4. Pick the branch, tap **Start**. Allow notifications (Android 13+) and, when asked, **Allow** running in the background.

Only the relay token, server address and branch are saved, encrypted with the Android Keystore
(EncryptedSharedPreferences). The password is never stored. Each phone shows up as its own relay on the server.

## The notification

| Text | Meaning |
|---|---|
| ReQue Print connected - `<branch>` | Online, jobs will print. |
| Connecting... | Starting or reconnecting. |
| Offline | No connection to the server; it keeps retrying (1 s up to 30 s). |
| Stopped: another device took over | Newest wins: another relay signed in for this branch. This phone stopped and will not reconnect. |
| Signed out. Sign in again | The server revoked this phone (signed out elsewhere) or the token is out of date. Open the screen and sign in again. |

The service is a foreground service (type data sync) so Android keeps it alive. If you leave it on, it restarts after a reboot.
**Stop** pauses it (and it stays off after reboot); **Sign out** also tells the server to revoke this phone's token.

## Battery setting

Tap **Allow background running** (or Settings > Apps > ReQue Print > Battery > Unrestricted). Some makers (Xiaomi, Oppo,
Vivo, Huawei, Samsung "sleeping apps") add their own kill list: allow auto-start / disable battery optimisation there too,
and keep the phone on charge.

## Limitations

- **Network printers only.** Stations set to Windows printer or Bluetooth COM get a failed ack ("This phone can only print to
  network printers") and show as failed on the web page. Use the desktop app for those.
- **No MAC healing.** Android can't read the ARP table, so the phone prints to the address ReQue has. If a printer's IP changes,
  jobs fail until it is updated. **Reserve a fixed IP** for each printer in the router (DHCP reservation).
- Printer status is a plain TCP connect check: only `ready` or `offline` (no paper-low / cover-open).
- The phone can't scan the network for printers; the web page's scan returns an empty list.
- Phone and printers must be on the same network (Wi-Fi), and the printer's port must be reachable from the phone.

## Manual phone test

1. Install the debug APK, sign in with the local server address, pick a branch, Start. The notification shows "connected".
2. On the ReQue web page the branch's relay shows online, and the station shows ready when the printer is reachable.
3. Place an order / print a bill: the ticket prints; the app lists the job with time, station and OK.
4. Switch off the printer: next job shows Failed in the app and a print warning on the web page; the station turns offline.
5. Sign in on a second device (desktop app or another phone) for the same branch: this phone shows "another device took over".
6. Turn off Wi-Fi: notification says Offline; turn it on: it reconnects. Reboot the phone: the notification returns by itself.
7. Sign out: notification disappears; the web page shows the relay offline and the old token is refused.

## Local protocol check (no phone)

`app/src/test/.../RelayClientLiveTest` runs the real client against the desktop repo's `tools/mock-socket-server.cjs`:
`RELAY_MOCK_URL=http://127.0.0.1:3999 ./gradlew testDebugUnitTest --tests "*RelayClientLiveTest"` (skipped when unset).
