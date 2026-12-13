# StudyBuddy LAN Connection Troubleshooting Guide

Because StudyBuddy runs 100% locally without any cloud or relay servers, your phone and PC must be able to reach each other directly on the local network.

---

## 1. Windows Firewall Rule (Most Common Fix)

Windows Defender Firewall often blocks incoming connections on port `8787` (WebSocket) or UDP `5353` (mDNS) when your Wi-Fi network is set to **Public**.

### Option A: Set Wi-Fi Profile to Private
1. Open **Windows Settings -> Network & internet -> Wi-Fi**.
2. Click your connected network name.
3. Change **Network profile type** from `Public` to `Private`.

### Option B: Add Explicit Firewall Rules (Admin PowerShell)
Run in an **Administrator PowerShell** window:
```powershell
New-NetFirewallRule -DisplayName "StudyBuddy WebSocket (TCP 8787)" -Direction Inbound -Protocol TCP -LocalPort 8787 -Action Allow -Profile Any
New-NetFirewallRule -DisplayName "StudyBuddy mDNS (UDP 5353)" -Direction Inbound -Protocol UDP -LocalPort 5353 -Action Allow -Profile Any
```

---

## 2. Router Client Isolation (AP Isolation / Campus / Guest Wi-Fi)

Many university dorms, cafes, hotels, and router "Guest" networks enable **Client Isolation** (also called **AP Isolation** or **Wireless Isolation**). This prevents devices on the same Wi-Fi from talking directly to each other.

**Symptoms:**
- PC shows a valid IP (e.g. `192.168.1.42`), firewall rule is added, yet the phone times out when scanning the QR code or entering the IP manually.
- `ping <phone-ip>` from PC returns `Request timed out` / `Destination host unreachable`.

**Fixes:**
1. Switch off **Guest Wi-Fi** and connect both devices to your main private Wi-Fi SSID.
2. In your router admin panel, disable **AP Isolation / Client Isolation**.
3. If you are on campus/public Wi-Fi where you cannot change router settings, use the **Phone Hotspot Fallback** below.

---

## 3. Phone Hotspot Fallback (Zero-Router Direct Link)

Your phone's personal Wi-Fi hotspot creates a direct local network between your phone and PC with no router isolation and zero internet data consumed by StudyBuddy.

1. Turn on **Mobile Hotspot** on your Android phone (you can even turn off Mobile Data if you want completely zero cellular usage).
2. Connect your PC to the phone's Wi-Fi hotspot.
3. Wait 3 seconds for StudyBuddy PC to detect the new LAN IP (usually `192.168.43.x` or `192.168.x.x` — use the **Network Adapter** dropdown in StudyBuddy PC if you also have VPN/WSL virtual adapters).
4. Scan the QR code or tap **Reconnect** on Android.

---

## 4. VPN / Virtual Adapter IP Mismatch

If your PC runs **WSL2, Docker, VMware, VirtualBox, or a VPN**, it may have multiple IPv4 addresses (e.g. `172.24.x.x` or `10.x.x.x`).
- In StudyBuddy PC, select your **Wi-Fi** adapter IP (usually `192.168.x.x`) from the **LAN IP** selector before generating a pairing QR code.
- Split-tunnel or kill-switch VPNs sometimes block local LAN traffic: enable **"Allow local network / LAN sharing"** in your VPN settings.
