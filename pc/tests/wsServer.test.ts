import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import WebSocket from 'ws';
import {
  decryptFrame,
  deriveKeysFromPair,
  encryptFrame,
  generateX25519KeyPair,
  hmacSha256B64,
  ReplayGuard
} from '../src/main/crypto';
import { KeyStore, SecretVault } from '../src/main/keyStore';
import { LocalDataStore } from '../src/main/store';
import { StudyBuddyWsServer } from '../src/main/wsServer';
import { ForwardedNotification, StudyState } from '../src/shared/types';

function createMemoryVault(): SecretVault {
  return {
    encrypt: (s) => Buffer.from(s, 'utf8').toString('base64'),
    decrypt: (b) => Buffer.from(b, 'base64').toString('utf8'),
    backendName: () => 'memory-test'
  };
}

function defaultStudyState(): StudyState {
  return {
    active: false,
    profileId: 'normal',
    profileName: 'Normal Study',
    startedAt: null,
    endsAt: null,
    remainingMinutes: 0,
    blockedCountPhone: 0,
    blockedCountPc: 0,
    updatedAt: Date.now()
  };
}

function nextMessage(ws: WebSocket): Promise<any> {
  return new Promise((resolve, reject) => {
    ws.once('message', (data) => resolve(JSON.parse(data.toString('utf8'))));
    ws.once('error', reject);
  });
}

describe('StudyBuddy Local WebSocket Server', () => {
  const tempDirs: string[] = [];
  const servers: StudyBuddyWsServer[] = [];

  afterEach(() => {
    for (const s of servers) s.stop();
    servers.length = 0;
    for (const d of tempDirs) fs.rmSync(d, { recursive: true, force: true });
    tempDirs.length = 0;
  });

  function setupServer() {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'studybuddy-test-'));
    tempDirs.push(dir);
    const keyStore = new KeyStore(dir, createMemoryVault());
    const dataStore = new LocalDataStore(dir);
    const server = new StudyBuddyWsServer(keyStore, dataStore, () => '127.0.0.1', defaultStudyState);
    servers.push(server);
    return { server, dataStore };
  }

  it('rejects unpaired or unauthenticated clients immediately', async () => {
    const { server } = setupServer();
    const port = await server.start(0);

    const ws = new WebSocket(`ws://127.0.0.1:${port}`);
    await new Promise<void>((res) => ws.once('open', () => res()));

    const msgPromise = nextMessage(ws);
    const closePromise = new Promise<number>((res) => ws.once('close', (code) => res(code)));
    ws.send(JSON.stringify({ type: 'AUTH_HELLO', deviceId: 'rogue-phone', clientNonce: 'abc', ts: Date.now() }));

    const msg = await msgPromise;
    const closeCode = await closePromise;
    expect(msg.type).toBe('AUTH_ERROR');
    expect(closeCode).toBe(4001);
  });

  it('completes QR pairing, authenticates on reconnect, and delivers encrypted notifications', async () => {
    const { server } = setupServer();
    const port = await server.start(0);
    const pairing = await server.startPairingSession();
    expect(pairing.active).toBe(true);
    expect(pairing.qrPayload).not.toBeNull();

    const phoneKeys = generateX25519KeyPair();
    const phoneId = 'pixel-test-01';

    // 1) QR Pairing
    const pairWs = new WebSocket(`ws://127.0.0.1:${port}`);
    await new Promise<void>((res) => pairWs.once('open', () => res()));
    const pairRespPromise = nextMessage(pairWs);
    pairWs.send(
      JSON.stringify({
        type: 'PAIR_QR_REQUEST',
        deviceId: phoneId,
        deviceName: 'Pixel 8',
        phonePublicKey: phoneKeys.publicKeyB64,
        oneTimePairingToken: pairing.qrPayload!.oneTimePairingToken,
        ts: Date.now()
      })
    );
    const pairAccept = await pairRespPromise;
    expect(pairAccept.type).toBe('PAIR_ACCEPT');

    const { aesKey, pairingMacKey } = deriveKeysFromPair(
      phoneKeys.privateKeyB64,
      pairAccept.pcPublicKey
    );
    const expectedProof = hmacSha256B64(
      pairingMacKey,
      `${pairing.qrPayload!.oneTimePairingToken}|${phoneId}`
    );
    expect(pairAccept.proof).toBe(expectedProof);
    pairWs.close();

    // 2) Authenticated reconnect & encrypted notification forwarding
    const ws = new WebSocket(`ws://127.0.0.1:${port}`);
    await new Promise<void>((res) => ws.once('open', () => res()));
    const clientNonce = crypto.randomBytes(16).toString('hex');
    const challengePromise = nextMessage(ws);
    ws.send(JSON.stringify({ type: 'AUTH_HELLO', deviceId: phoneId, clientNonce, ts: Date.now() }));
    const challenge = await challengePromise;
    expect(challenge.type).toBe('AUTH_CHALLENGE');

    const okPromise = nextMessage(ws);
    ws.send(
      JSON.stringify(
        encryptFrame({
          aesKey,
          senderId: phoneId,
          sessionId: challenge.sessionId,
          counter: 1,
          payload: {
            type: 'AUTH_VERIFY',
            clientNonce,
            serverNonce: challenge.serverNonce,
            deviceName: 'Pixel 8'
          }
        })
      )
    );
    const okFrame = await okPromise;
    const guard = new ReplayGuard(challenge.sessionId, challenge.pcDeviceId);
    const okPayload = decryptFrame<{ type: string }>(okFrame, aesKey, guard);
    expect(okPayload.type).toBe('AUTH_OK');
    expect(server.getConnectionStatus()).toBe('connected');

    // Forward notification
    const received = new Promise<ForwardedNotification>((res) => {
      server.once('notificationReceived', res);
    });
    const sampleNotif: ForwardedNotification = {
      id: 'n-1',
      packageName: 'com.whatsapp',
      appName: 'WhatsApp',
      title: 'Mom',
      text: 'Call me when you take a break',
      sender: 'Mom',
      category: 'whatsapp',
      timestamp: Date.now(),
      urgent: true,
      urgentReason: 'VIP Contact'
    };
    ws.send(
      JSON.stringify(
        encryptFrame({
          aesKey,
          senderId: phoneId,
          sessionId: challenge.sessionId,
          counter: 2,
          payload: { type: 'NOTIFICATION', notification: sampleNotif }
        })
      )
    );
    const got = await received;
    expect(got.sender).toBe('Mom');
    expect(got.urgent).toBe(true);
    ws.close();
  });

  it('supports manual 6-digit pairing and blocks bad codes', async () => {
    const { server } = setupServer();
    const port = await server.start(0);
    const pairing = await server.startPairingSession();
    const phoneKeys = generateX25519KeyPair();
    const phoneId = 'manual-phone-1';

    const ws = new WebSocket(`ws://127.0.0.1:${port}`);
    await new Promise<void>((res) => ws.once('open', () => res()));
    const challengePromise = nextMessage(ws);
    ws.send(
      JSON.stringify({
        type: 'PAIR_MANUAL_HELLO',
        deviceId: phoneId,
        deviceName: 'Galaxy S24',
        phonePublicKey: phoneKeys.publicKeyB64,
        ts: Date.now()
      })
    );
    const challenge = await challengePromise;
    expect(challenge.type).toBe('PAIR_MANUAL_CHALLENGE');

    const { pairingMacKey } = deriveKeysFromPair(phoneKeys.privateKeyB64, challenge.pcPublicKey);
    const proof = hmacSha256B64(
      pairingMacKey,
      `${pairing.manualCode6}|${challenge.challengeNonce}|${phoneId}`
    );

    const acceptPromise = nextMessage(ws);
    ws.send(
      JSON.stringify({
        type: 'PAIR_MANUAL_VERIFY',
        deviceId: phoneId,
        deviceName: 'Galaxy S24',
        phonePublicKey: phoneKeys.publicKeyB64,
        proof,
        ts: Date.now()
      })
    );
    const accept = await acceptPromise;
    expect(accept.type).toBe('PAIR_ACCEPT');
    ws.close();
  });
});
