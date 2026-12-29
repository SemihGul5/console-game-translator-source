# Samsung Tizen receiver

This is a Tizen Web app, not an Android APK. After setup, check that HDMI gameplay and the sample subtitle are visible together. Having trouble? Send your TV model, a description and a screenshot to abrebostudio@gmail.com so we can help.

Our app on an Android phone can install this app on the TV by itself (TV pairing → Samsung Tizen →
"Not installed yet"). The steps below are for a computer.

## First installation from a computer

1. Install Tizen Studio, TV Extensions and Samsung Certificate Extension:
   https://developer.samsung.com/smarttv/develop/getting-started/setting-up-sdk/installing-tv-sdk.html
2. Put the TV and computer on the same LAN. Open Apps on the TV, enter `12345`,
   enable Developer Mode and enter the **computer's IPv4**, then restart the TV.
   https://developer.samsung.com/smarttv/develop/getting-started/using-sdk/tv-device.html
3. Create a Samsung **TV** certificate profile in Certificate Manager, including
   the TV DUID. Connect through Device Manager and select "Permit to install
   applications". Keep your signing keys private and retain them for updates.
   https://developer.samsung.com/smarttv/develop/getting-started/setting-up-sdk/creating-certificates.html
4. Extract this archive and build/sign with your certificate profile:

   ```powershell
   .\package.ps1 -CertificateProfile 'YourProfile' -TizenCli 'C:\tizen-studio\tools\ide\bin\tizen.bat'
   ```

5. Install the generated `.wgt` using Tizen Studio or its CLI. Substitute the
   actual filename from `output` and the TV serial from `sdb devices`:

   ```powershell
   C:\tizen-studio\tools\sdb.exe devices
   C:\tizen-studio\tools\ide\bin\tizen.bat install -s TV_SERIAL -n Receiver.wgt -- .\output
   C:\tizen-studio\tools\ide\bin\tizen.bat run -s TV_SERIAL -p CGTransTV1.Receiver
   ```

   https://developer.samsung.com/smarttv/develop/getting-started/using-sdk/command-line-interface.html

Ordinary `.wgt` files cannot be installed from USB on consumer Samsung TVs.

## Each session

On the phone, open TV pairing → Samsung Tizen and press "Open on TV and connect".
The TV finds the phone on the home network; a TV you connected before is not asked
for a code. If it does not find the phone, enter the **phone's IPv4:port address**
and six-digit code on the TV. Codes last ten minutes (two in older phone versions)
and lock after five failures. A successful pairing consumes the code.

The TV tries to open the console's HDMI input by itself. If there is no picture,
choose the input and press "Open this HDMI input". Confirm **only when gameplay and
text are both visible**; you are asked once. Keep the receiver open. Home or another
app lets the connection go and empties the screen; back in front, the last
subtitle is drawn at once, the same HDMI input is shown again and, while the phone
session runs, no new test is needed. A short Wi-Fi drop keeps the text for up to
10 seconds; a longer one clears it and asks for a new test. Back opens settings.
The TV screensaver is off while subtitles are on. In cover mode (receiver 1.1.0+)
translations are drawn over the English line by the Android TV receiver's rules;
older phones send no covers and the fixed subtitle area is used as before. No TV screen capture occurs: OCR uses PS5 Remote Play on the phone.

Use a trusted home LAN. This mode sends subtitle text and styling without
encryption; PSN/Google credentials and video are never sent. Do not forward ports.

Check HDMI audio, multiple subtitle regions, styling, stop/clear, network loss,
phone screen off, restarts and a 30-minute session on your TV. Compare game mode,
HDR, VRR, 4K/120Hz and latency: TVWindow support does not guarantee their retention.

TVWindow API:
https://developer.samsung.com/smarttv/develop/api-references/tizen-web-device-api-references/tvwindow-api.html
