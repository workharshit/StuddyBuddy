import fs from 'node:fs';
import path from 'node:path';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { generateX25519KeyPair, RawKeyPair } from './crypto';

const execFileAsync = promisify(execFile);

export interface StoredKeyMaterial {
  pcDeviceId: string;
  pcKeyPair: RawKeyPair;
  // Map of phone deviceId -> base64 AES-256-GCM shared key
  pairedSecrets: Record<string, string>;
}

export interface SecretVault {
  encrypt(plaintext: string): string;
  decrypt(encoded: string): string;
  backendName(): string;
}

/**
 * Uses Electron's OS-backed safeStorage (Windows DPAPI / Credential protection,
 * macOS Keychain, Linux libsecret/kwallet). When running in headless unit tests,
 * a fallback/in-memory vault can be injected.
 */
export function createElectronSafeStorageVault(): SecretVault {
  // Dynamically require electron so pure Node unit tests don't crash importing this file
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  const { safeStorage } = require('electron') as typeof import('electron');
  if (!safeStorage.isEncryptionAvailable()) {
    throw new Error('OS safeStorage encryption is unavailable');
  }
  return {
    encrypt: (plaintext: string) => safeStorage.encryptString(plaintext).toString('base64'),
    decrypt: (encoded: string) => safeStorage.decryptString(Buffer.from(encoded, 'base64')),
    backendName: () =>
      process.platform === 'win32'
        ? 'Windows DPAPI / Credential Store'
        : process.platform === 'darwin'
          ? 'macOS Keychain'
          : 'Linux Secret Service'
  };
}

/**
 * Registers a metadata marker in Windows Credential Manager for visibility in Control Panel
 * without risking cmdkey length truncation on long JSON blobs (secrets themselves remain
 * encrypted via Electron safeStorage DPAPI in local keychain file).
 */
export async function syncWindowsCredentialMarker(pcDeviceId: string): Promise<void> {
  if (process.platform !== 'win32') return;
  try {
    await execFileAsync('cmdkey.exe', [
      '/generic:StudyBuddy_P2P_Identity',
      `/user:${pcDeviceId}`,
      '/pass:DPAPI_PROTECTED_KEY_STORE'
    ]);
  } catch {
    // Non-fatal: safeStorage already protects the actual key material
  }
}

export class KeyStore {
  private readonly filePath: string;
  private cache: StoredKeyMaterial | null = null;

  constructor(
    storageDir: string,
    private readonly vault: SecretVault
  ) {
    fs.mkdirSync(storageDir, { recursive: true });
    this.filePath = path.join(storageDir, 'keys.vault');
  }

  loadOrCreateIdentity(createId: () => string): StoredKeyMaterial {
    if (this.cache) return this.cache;

    if (fs.existsSync(this.filePath)) {
      const encoded = fs.readFileSync(this.filePath, 'utf8').trim();
      const rawJson = this.vault.decrypt(encoded);
      this.cache = JSON.parse(rawJson) as StoredKeyMaterial;
      return this.cache;
    }

    const material: StoredKeyMaterial = {
      pcDeviceId: createId(),
      pcKeyPair: generateX25519KeyPair(),
      pairedSecrets: {}
    };
    this.save(material);
    void syncWindowsCredentialMarker(material.pcDeviceId);
    return material;
  }

  save(material: StoredKeyMaterial): void {
    this.cache = material;
    const encrypted = this.vault.encrypt(JSON.stringify(material));
    fs.writeFileSync(this.filePath, encrypted, { encoding: 'utf8', mode: 0o600 });
  }

  setPairedSecret(deviceId: string, aesKeyB64: string): void {
    const material = this.cache;
    if (!material) throw new Error('KeyStore not initialized');
    material.pairedSecrets[deviceId] = aesKeyB64;
    this.save(material);
  }

  getPairedSecret(deviceId: string): Buffer | null {
    const b64 = this.cache?.pairedSecrets[deviceId];
    return b64 ? Buffer.from(b64, 'base64') : null;
  }

  removePairedSecret(deviceId: string): void {
    if (!this.cache) return;
    delete this.cache.pairedSecrets[deviceId];
    this.save(this.cache);
  }
}
