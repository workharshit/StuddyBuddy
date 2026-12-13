import crypto from 'node:crypto';

const X25519_PKCS8_PREFIX = Buffer.from('302e020100300506032b656e04220420', 'hex');
const X25519_SPKI_PREFIX = Buffer.from('302a300506032b656e032100', 'hex');

export const HKDF_SALT = Buffer.from('StudyBuddy-HKDF-Salt-v1', 'utf8');
export const HKDF_AES_INFO = Buffer.from('StudyBuddy-AES256GCM-v1', 'utf8');
export const HKDF_PAIR_INFO = Buffer.from('StudyBuddy-PairingProof-v1', 'utf8');
export const MAX_CLOCK_SKEW_MS = 120_000;

export interface RawKeyPair {
  publicKeyB64: string;
  privateKeyB64: string;
}

export interface EncryptedFrame {
  v: 1;
  type: 'ENC';
  senderId: string;
  sessionId: string;
  counter: number;
  ts: number;
  nonce: string;
  ciphertext: string;
}

export function generateX25519KeyPair(): RawKeyPair {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('x25519');
  const spki = publicKey.export({ format: 'der', type: 'spki' });
  const pkcs8 = privateKey.export({ format: 'der', type: 'pkcs8' });
  const rawPub = spki.subarray(X25519_SPKI_PREFIX.length);
  const rawPriv = pkcs8.subarray(X25519_PKCS8_PREFIX.length);
  if (rawPub.length !== 32 || rawPriv.length !== 32) {
    throw new Error('Unexpected X25519 raw key length');
  }
  return {
    publicKeyB64: rawPub.toString('base64'),
    privateKeyB64: rawPriv.toString('base64')
  };
}

export function computeX25519SharedSecret(privateKeyB64: string, peerPublicKeyB64: string): Buffer {
  const rawPriv = Buffer.from(privateKeyB64, 'base64');
  const rawPub = Buffer.from(peerPublicKeyB64, 'base64');
  if (rawPriv.length !== 32 || rawPub.length !== 32) {
    throw new Error('X25519 keys must be 32 raw bytes');
  }
  const privKey = crypto.createPrivateKey({
    key: Buffer.concat([X25519_PKCS8_PREFIX, rawPriv]),
    format: 'der',
    type: 'pkcs8'
  });
  const pubKey = crypto.createPublicKey({
    key: Buffer.concat([X25519_SPKI_PREFIX, rawPub]),
    format: 'der',
    type: 'spki'
  });
  const secret = crypto.diffieHellman({ privateKey: privKey, publicKey: pubKey });
  // RFC 7748: reject all-zero shared secrets from low-order points
  let nonZero = 0;
  for (const byte of secret) {
    nonZero |= byte;
  }
  if (nonZero === 0) {
    throw new Error('Rejected low-order X25519 public key (all-zero shared secret)');
  }
  return secret;
}

export function deriveSessionKeys(sharedSecret: Buffer): { aesKey: Buffer; pairingMacKey: Buffer } {
  const aesKey = Buffer.from(crypto.hkdfSync('sha256', sharedSecret, HKDF_SALT, HKDF_AES_INFO, 32));
  const pairingMacKey = Buffer.from(crypto.hkdfSync('sha256', sharedSecret, HKDF_SALT, HKDF_PAIR_INFO, 32));
  return { aesKey, pairingMacKey };
}

export function deriveKeysFromPair(privateKeyB64: string, peerPublicKeyB64: string) {
  const sharedSecret = computeX25519SharedSecret(privateKeyB64, peerPublicKeyB64);
  return deriveSessionKeys(sharedSecret);
}

export function hmacSha256B64(key: Buffer, message: string): string {
  return crypto.createHmac('sha256', key).update(message, 'utf8').digest('base64');
}

export function constantTimeVerifyB64(expectedB64: string, actualB64: string): boolean {
  const a = Buffer.from(expectedB64, 'base64');
  const b = Buffer.from(actualB64, 'base64');
  if (a.length !== b.length || a.length === 0) {
    return false;
  }
  return crypto.timingSafeEqual(a, b);
}

export function buildAad(v: number, senderId: string, sessionId: string, counter: number, ts: number): Buffer {
  return Buffer.from(`${v}|${senderId}|${sessionId}|${counter}|${ts}`, 'utf8');
}

export function encryptFrame(params: {
  aesKey: Buffer;
  senderId: string;
  sessionId: string;
  counter: number;
  ts?: number;
  payload: unknown;
}): EncryptedFrame {
  const v = 1 as const;
  const ts = params.ts ?? Date.now();
  const nonce = crypto.randomBytes(12);
  const aad = buildAad(v, params.senderId, params.sessionId, params.counter, ts);
  const plaintext = Buffer.from(JSON.stringify(params.payload), 'utf8');

  const cipher = crypto.createCipheriv('aes-256-gcm', params.aesKey, nonce);
  cipher.setAAD(aad);
  const encrypted = Buffer.concat([cipher.update(plaintext), cipher.final()]);
  const tag = cipher.getAuthTag();
  const combined = Buffer.concat([encrypted, tag]);

  return {
    v,
    type: 'ENC',
    senderId: params.senderId,
    sessionId: params.sessionId,
    counter: params.counter,
    ts,
    nonce: nonce.toString('base64'),
    ciphertext: combined.toString('base64')
  };
}

export class ReplayGuard {
  private lastCounter = 0;

  constructor(
    private readonly expectedSessionId: string,
    private readonly expectedSenderId: string,
    private readonly maxSkewMs: number = MAX_CLOCK_SKEW_MS
  ) {}

  validate(frame: EncryptedFrame, nowMs: number = Date.now()): void {
    if (frame.v !== 1 || frame.type !== 'ENC') {
      throw new Error('Invalid frame version or type');
    }
    if (frame.senderId !== this.expectedSenderId) {
      throw new Error('Sender mismatch');
    }
    if (frame.sessionId !== this.expectedSessionId) {
      throw new Error('Session ID mismatch');
    }
    if (!Number.isInteger(frame.counter) || frame.counter <= this.lastCounter) {
      throw new Error(`Replay or out-of-order counter: got ${frame.counter}, last ${this.lastCounter}`);
    }
    if (!Number.isFinite(frame.ts) || Math.abs(nowMs - frame.ts) > this.maxSkewMs) {
      throw new Error('Timestamp outside acceptable clock skew window');
    }
  }

  commit(counter: number): void {
    this.lastCounter = counter;
  }
}

export function decryptFrame<T = unknown>(
  frame: EncryptedFrame,
  aesKey: Buffer,
  replayGuard?: ReplayGuard,
  nowMs: number = Date.now()
): T {
  if (replayGuard) {
    replayGuard.validate(frame, nowMs);
  }
  const nonce = Buffer.from(frame.nonce, 'base64');
  const combined = Buffer.from(frame.ciphertext, 'base64');
  if (nonce.length !== 12) {
    throw new Error('Invalid GCM nonce length');
  }
  if (combined.length < 16) {
    throw new Error('Ciphertext too short for GCM tag');
  }

  const ciphertext = combined.subarray(0, combined.length - 16);
  const tag = combined.subarray(combined.length - 16);
  const aad = buildAad(frame.v, frame.senderId, frame.sessionId, frame.counter, frame.ts);

  const decipher = crypto.createDecipheriv('aes-256-gcm', aesKey, nonce);
  decipher.setAAD(aad);
  decipher.setAuthTag(tag);

  const decrypted = Buffer.concat([decipher.update(ciphertext), decipher.final()]);
  if (replayGuard) {
    replayGuard.commit(frame.counter);
  }
  return JSON.parse(decrypted.toString('utf8')) as T;
}
