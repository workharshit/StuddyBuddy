import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  computeX25519SharedSecret,
  decryptFrame,
  deriveKeysFromPair,
  encryptFrame,
  generateX25519KeyPair,
  ReplayGuard
} from '../src/main/crypto';

describe('StudyBuddy Cryptography & Replay Protection', () => {
  it('matches shared cross-platform RFC 7748 + HKDF + AES-256-GCM vectors', () => {
    const vectorsPath = path.resolve(__dirname, '..', '..', 'shared', 'protocol-vectors.json');
    const vectors = JSON.parse(fs.readFileSync(vectorsPath, 'utf8'));

    const sharedA = computeX25519SharedSecret(vectors.alicePrivateKeyB64, vectors.bobPublicKeyB64);
    const sharedB = computeX25519SharedSecret(vectors.bobPrivateKeyB64, vectors.alicePublicKeyB64);
    expect(sharedA.toString('base64')).toBe(vectors.sharedSecretB64);
    expect(sharedB.toString('base64')).toBe(vectors.sharedSecretB64);

    const { aesKey, pairingMacKey } = deriveKeysFromPair(
      vectors.alicePrivateKeyB64,
      vectors.bobPublicKeyB64
    );
    expect(aesKey.toString('base64')).toBe(vectors.aesKeyB64);
    expect(pairingMacKey.toString('base64')).toBe(vectors.pairingMacKeyB64);

    const guard = new ReplayGuard('sess-deadbeef01', 'phone-test-01');
    const decrypted = decryptFrame(vectors.frame, aesKey, guard, vectors.frame.ts + 5000);
    expect(JSON.stringify(decrypted)).toBe(vectors.expectedPlaintext);
  });

  it('rejects replayed counters, stale timestamps, and tampered frames', () => {
    const alice = generateX25519KeyPair();
    const bob = generateX25519KeyPair();
    const { aesKey } = deriveKeysFromPair(alice.privateKeyB64, bob.publicKeyB64);

    const guard = new ReplayGuard('sess-1', 'phone-1');
    const now = 1_765_630_000_000;

    const frame1 = encryptFrame({
      aesKey,
      senderId: 'phone-1',
      sessionId: 'sess-1',
      counter: 1,
      ts: now,
      payload: { type: 'PING', sentAt: now }
    });
    expect(decryptFrame(frame1, aesKey, guard, now)).toEqual({ type: 'PING', sentAt: now });

    // Replay same counter
    expect(() => decryptFrame(frame1, aesKey, guard, now + 100)).toThrow(/Replay/);

    // Tampered AAD timestamp
    const frame2 = encryptFrame({
      aesKey,
      senderId: 'phone-1',
      sessionId: 'sess-1',
      counter: 2,
      ts: now + 500,
      payload: { type: 'PING', sentAt: now }
    });
    expect(() =>
      decryptFrame({ ...frame2, ts: now + 501 }, aesKey, guard, now + 501)
    ).toThrow();

    // Stale timestamp outside 120s window
    const staleFrame = encryptFrame({
      aesKey,
      senderId: 'phone-1',
      sessionId: 'sess-1',
      counter: 3,
      ts: now - 300_000,
      payload: { type: 'PING', sentAt: now }
    });
    expect(() => decryptFrame(staleFrame, aesKey, guard, now)).toThrow(/clock skew/);
  });

  it('rejects all-zero low-order X25519 public keys', () => {
    const alice = generateX25519KeyPair();
    const zeroPub = Buffer.alloc(32, 0).toString('base64');
    expect(() => computeX25519SharedSecret(alice.privateKeyB64, zeroPub)).toThrow();
  });
});
