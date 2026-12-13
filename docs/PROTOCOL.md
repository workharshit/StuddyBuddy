# StudyBuddy P2P Protocol & Cryptography Specification (v1)

## 1. Transport & Discovery
- **Transport**: Plain WebSocket (`ws://<pcIp>:<port>`) over LAN only (default port `8787`). Application-layer confidentiality, integrity, and replay protection are enforced via AES-256-GCM.
- **Service Discovery**: mDNS / Bonjour advertising `_focusbridge._tcp` on the local subnet.
  - TXT fields:
    - `v=1`
    - `port=8787`
    - `deviceId=<pcDeviceId>`
    - `name=<pcName>`

## 2. Cryptographic Primitives
- **Key Agreement**: X25519 (RFC 7748) using raw 32-byte keys encoded as Base64 on the wire. All-zero shared secrets are rejected.
- **Key Derivation**: HKDF-SHA256:
  - Session encryption key (`32 bytes`):
    - `salt = "StudyBuddy-HKDF-Salt-v1"`
    - `info = "StudyBuddy-AES256GCM-v1"`
  - Pairing verification MAC key (`32 bytes`):
    - `salt = "StudyBuddy-HKDF-Salt-v1"`
    - `info = "StudyBuddy-PairingProof-v1"`
- **Authenticated Encryption**: AES-256-GCM:
  - `nonce`: 12 bytes (96-bit CSPRNG, unique per message).
  - `AAD`: UTF-8 bytes of `"${v}|${senderId}|${sessionId}|${counter}|${ts}"`.
  - `ciphertext`: Ciphertext concatenated with 16-byte (128-bit) authentication tag.

## 3. Pairing Flows

### 3.1 QR Code Pairing
PC displays a QR code encoding:
```json
{
  "pcIp": "192.168.1.42",
  "port": 8787,
  "pcPublicKey": "<base64-32-bytes>",
  "oneTimePairingToken": "<32-hex-chars>",
  "deviceId": "<pc-uuid>",
  "deviceName": "Study-Laptop"
}
```
1. Phone connects to `ws://<pcIp>:<port>` and sends `PAIR_QR_REQUEST` with `{ deviceId, deviceName, phonePublicKey, oneTimePairingToken, ts }`.
2. PC verifies `oneTimePairingToken` (single-use, 5-minute TTL), consumes it, computes `sharedKey` and `pairingMacKey`, stores the paired phone, and replies `PAIR_ACCEPT` containing `proof = HMAC-SHA256(pairingMacKey, oneTimePairingToken + "|" + deviceId)`.
3. Phone verifies `proof` and persists `{ pcDeviceId, pcPublicKey, sharedKey }` in Android Keystore.

### 3.2 Manual Pairing (IP + 6-Digit Code)
1. Phone connects to `ws://<ip>:<port>` and sends `PAIR_MANUAL_HELLO` `{ deviceId, deviceName, phonePublicKey }`.
2. PC responds with `PAIR_MANUAL_CHALLENGE` `{ pcDeviceId, pcDeviceName, pcPublicKey, challengeNonce }`.
3. Both derive `pairingMacKey` via X25519 + HKDF-SHA256.
4. Phone sends `PAIR_MANUAL_VERIFY` with `proof = HMAC-SHA256(pairingMacKey, code6 + "|" + challengeNonce + "|" + deviceId)`.
5. PC verifies `proof` in constant time (max 5 failed attempts per pairing window) and replies `PAIR_ACCEPT` with `proof = HMAC-SHA256(pairingMacKey, code6 + "|" + challengeNonce + "|" + pcDeviceId)`.

## 4. Authenticated Session Handshake (Reconnect)
Every WebSocket connection from a previously paired device must authenticate before any encrypted application message is accepted:
1. Phone -> PC: `AUTH_HELLO` `{ type: "AUTH_HELLO", deviceId, clientNonce, ts }`
2. PC checks `deviceId` exists in local paired store (if not, closes with code `4001`).
3. PC -> Phone: `AUTH_CHALLENGE` `{ type: "AUTH_CHALLENGE", pcDeviceId, serverNonce, sessionId, authTag }` where `authTag = HMAC-SHA256(sharedKey, "PC-AUTH|" + deviceId + "|" + clientNonce + "|" + serverNonce + "|" + sessionId)`.
4. Phone verifies `authTag`, resets outbound `counter = 1`, and sends encrypted `ENC` frame containing `AUTH_VERIFY` `{ type: "AUTH_VERIFY", clientNonce, serverNonce, deviceName }`.
5. PC decrypts and verifies both nonces, marks session authenticated, and sends encrypted `AUTH_OK`.

## 5. Encrypted Message Envelope & Replay Protection
```json
{
  "v": 1,
  "type": "ENC",
  "senderId": "<deviceId>",
  "sessionId": "<sessionId>",
  "counter": 2,
  "ts": 1765630005000,
  "nonce": "<base64-12-bytes>",
  "ciphertext": "<base64-ciphertext-plus-tag>"
}
```
Receiver validates:
1. Socket is authenticated and `senderId` matches the authenticated peer.
2. `sessionId` matches the active connection's `sessionId`.
3. `counter > lastReceivedCounter` (strictly monotonic per session).
4. `|now - ts| <= 120000` ms.
5. AES-256-GCM tag verifies over `ciphertext` with `AAD` and `nonce`.

## 6. Encrypted Inner Payloads
- `PING` / `PONG`: Heartbeat keep-alive (`{ type: "PING", sentAt }`).
- `NOTIFICATION`: Forwarded notification or call alert (`{ id, packageName, appName, title, text, sender, category, timestamp, urgent, urgentReason }`).
- `STUDY_STATE`: Study Mode sync (`{ active, profile, endsAt, remainingMinutes, blockedCount, updatedAt }`).
- `TEST_ALERT`: Diagnostic test message triggered from Android or PC.
- `UNPAIR`: Revoke pairing locally and close connection.
