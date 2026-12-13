import crypto from 'node:crypto';
import EventEmitter from 'node:events';
import QRCode from 'qrcode';
import { WebSocket, WebSocketServer } from 'ws';
import {
  ConnectionStatus,
  ForwardedNotification,
  PairedDeviceInfo,
  PairingQrPayload,
  PairingSessionInfo,
  PhoneControlState,
  StudyState
} from '../shared/types';
import {
  constantTimeVerifyB64,
  decryptFrame,
  deriveKeysFromPair,
  encryptFrame,
  hmacSha256B64,
  ReplayGuard
} from './crypto';
import { KeyStore } from './keyStore';
import {
  ClientHandshakeMessage,
  EncryptedInnerPayload,
  isEncryptedFrame,
  ServerHandshakeMessage
} from './protocol';
import { LocalDataStore } from './store';

const PAIRING_TTL_MS = 5 * 60 * 1000;
const MAX_MANUAL_ATTEMPTS = 5;
const HEARTBEAT_INTERVAL_MS = 15_000;
const HEARTBEAT_TIMEOUT_MS = 45_000;
const AUTH_HANDSHAKE_TIMEOUT_MS = 10_000;

interface ActivePairingSession {
  oneTimePairingToken: string;
  manualCode6: string;
  expiresAt: number;
  attemptsRemaining: number;
  pendingChallenges: Map<string, { challengeNonce: string; phonePublicKey: string }>;
}

interface AuthenticatedSocketState {
  deviceId: string;
  deviceName: string;
  aesKey: Buffer;
  sessionId: string;
  outboundCounter: number;
  replayGuard: ReplayGuard;
  lastActivityAt: number;
}

interface UnauthenticatedSocketState {
  pendingAuth?: {
    deviceId: string;
    clientNonce: string;
    serverNonce: string;
    sessionId: string;
    aesKey: Buffer;
  };
  authDeadlineTimer?: NodeJS.Timeout;
}

export interface StudyBuddyServerEvents {
  statusChanged: [status: ConnectionStatus, deviceName: string | null];
  notificationReceived: [notif: ForwardedNotification];
  testAlertReceived: [message: string, senderDeviceName: string];
  studyStateReceived: [studyState: StudyState];
  phoneControlReceived: [state: PhoneControlState];
  pairedDevicesChanged: [devices: PairedDeviceInfo[]];
  pairingChanged: [pairing: PairingSessionInfo];
}

export class StudyBuddyWsServer extends EventEmitter<StudyBuddyServerEvents> {
  private wss: WebSocketServer | null = null;
  private activeClient: { ws: WebSocket; auth: AuthenticatedSocketState } | null = null;
  private unauthSockets = new Map<WebSocket, UnauthenticatedSocketState>();
  private pairingSession: ActivePairingSession | null = null;
  private heartbeatTimer: NodeJS.Timeout | null = null;
  private boundPort = 8787;

  constructor(
    private readonly keyStore: KeyStore,
    private readonly dataStore: LocalDataStore,
    private readonly getAdvertisedIp: () => string,
    private readonly getStudyState: () => StudyState
  ) {
    super();
  }

  start(port: number): Promise<number> {
    return new Promise((resolve, reject) => {
      this.stop();
      const wss = new WebSocketServer({ host: '0.0.0.0', port });
      this.wss = wss;

      wss.once('error', (err) => {
        reject(err);
      });

      wss.once('listening', () => {
        const addr = wss.address();
        this.boundPort = typeof addr === 'object' && addr ? addr.port : port;
        this.startHeartbeatLoop();
        this.emitStatus();
        resolve(this.boundPort);
      });

      wss.on('connection', (ws) => this.handleConnection(ws));
    });
  }

  stop(): void {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
    for (const [ws, state] of this.unauthSockets.entries()) {
      if (state.authDeadlineTimer) clearTimeout(state.authDeadlineTimer);
      try {
        ws.close(1001, 'Server stopping');
      } catch {
        // ignore
      }
    }
    this.unauthSockets.clear();
    if (this.activeClient) {
      try {
        this.activeClient.ws.close(1001, 'Server stopping');
      } catch {
        // ignore
      }
      this.activeClient = null;
    }
    if (this.wss) {
      try {
        this.wss.close();
      } catch {
        // ignore
      }
      this.wss = null;
    }
    this.emitStatus();
  }

  getPort(): number {
    return this.boundPort;
  }

  getConnectionStatus(): ConnectionStatus {
    if (this.activeClient && this.activeClient.ws.readyState === WebSocket.OPEN) {
      return 'connected';
    }
    if (this.wss && (this.dataStore.getState().pairedDevices.length > 0 || this.pairingSession !== null)) {
      return 'searching';
    }
    return 'disconnected';
  }

  getConnectedDeviceName(): string | null {
    return this.activeClient?.auth.deviceName ?? null;
  }

  async startPairingSession(): Promise<PairingSessionInfo> {
    const oneTimePairingToken = crypto.randomBytes(16).toString('hex');
    const manualCode6 = String(crypto.randomInt(100_000, 1_000_000));
    this.pairingSession = {
      oneTimePairingToken,
      manualCode6,
      expiresAt: Date.now() + PAIRING_TTL_MS,
      attemptsRemaining: MAX_MANUAL_ATTEMPTS,
      pendingChallenges: new Map()
    };
    const info = await this.getPairingInfo();
    this.emit('pairingChanged', info);
    return info;
  }

  cancelPairingSession(): PairingSessionInfo {
    this.pairingSession = null;
    const info: PairingSessionInfo = {
      active: false,
      qrPayload: null,
      qrDataUrl: null,
      manualCode6: null,
      expiresAt: null,
      attemptsRemaining: 0
    };
    this.emit('pairingChanged', info);
    return info;
  }

  async getPairingInfo(): Promise<PairingSessionInfo> {
    if (!this.pairingSession || Date.now() > this.pairingSession.expiresAt) {
      this.pairingSession = null;
      return {
        active: false,
        qrPayload: null,
        qrDataUrl: null,
        manualCode6: null,
        expiresAt: null,
        attemptsRemaining: 0
      };
    }

    const identity = this.keyStore.loadOrCreateIdentity(() => crypto.randomUUID());
    const qrPayload: PairingQrPayload = {
      pcIp: this.getAdvertisedIp(),
      port: this.boundPort,
      pcPublicKey: identity.pcKeyPair.publicKeyB64,
      oneTimePairingToken: this.pairingSession.oneTimePairingToken,
      deviceId: identity.pcDeviceId,
      deviceName: this.dataStore.getState().settings.pcDeviceName
    };
    const qrDataUrl = await QRCode.toDataURL(JSON.stringify(qrPayload), {
      margin: 4,
      width: 280,
      errorCorrectionLevel: 'M',
      color: {
        dark: '#000000',
        light: '#FFFFFF'
      }
    });
    return {
      active: true,
      qrPayload,
      qrDataUrl,
      manualCode6: this.pairingSession.manualCode6,
      expiresAt: this.pairingSession.expiresAt,
      attemptsRemaining: this.pairingSession.attemptsRemaining
    };
  }

  sendEncryptedPayload(payload: EncryptedInnerPayload): boolean {
    if (!this.activeClient || this.activeClient.ws.readyState !== WebSocket.OPEN) {
      return false;
    }
    const { ws, auth } = this.activeClient;
    const identity = this.keyStore.loadOrCreateIdentity(() => crypto.randomUUID());
    const frame = encryptFrame({
      aesKey: auth.aesKey,
      senderId: identity.pcDeviceId,
      sessionId: auth.sessionId,
      counter: ++auth.outboundCounter,
      payload
    });
    ws.send(JSON.stringify(frame));
    return true;
  }

  unpairDevice(deviceId: string): void {
    if (this.activeClient?.auth.deviceId === deviceId) {
      this.sendEncryptedPayload({ type: 'UNPAIR', reason: 'Unpaired on PC' });
      this.activeClient.ws.close(4003, 'Unpaired');
      this.activeClient = null;
    }
    this.keyStore.removePairedSecret(deviceId);
    this.dataStore.removePairedDevice(deviceId);
    this.emit('pairedDevicesChanged', this.dataStore.getState().pairedDevices);
    this.emitStatus();
  }

  private emitStatus(): void {
    this.emit('statusChanged', this.getConnectionStatus(), this.getConnectedDeviceName());
  }

  private handleConnection(ws: WebSocket): void {
    const state: UnauthenticatedSocketState = {
      authDeadlineTimer: setTimeout(() => {
        if (this.unauthSockets.has(ws)) {
          ws.close(4008, 'Authentication timeout');
          this.unauthSockets.delete(ws);
        }
      }, AUTH_HANDSHAKE_TIMEOUT_MS)
    };
    this.unauthSockets.set(ws, state);

    ws.on('message', (data) => {
      try {
        const raw = typeof data === 'string' ? data : data.toString('utf8');
        const parsed = JSON.parse(raw) as unknown;

        if (this.activeClient?.ws === ws) {
          this.handleAuthenticatedMessage(ws, this.activeClient.auth, parsed);
        } else {
          this.handleUnauthenticatedMessage(ws, parsed);
        }
      } catch (err) {
        this.sendJson(ws, {
          type: 'AUTH_ERROR',
          code: 'INVALID_FRAME',
          message: err instanceof Error ? err.message : 'Invalid message'
        });
        ws.close(4002, 'Invalid message');
      }
    });

    ws.on('close', () => {
      const unauth = this.unauthSockets.get(ws);
      if (unauth?.authDeadlineTimer) clearTimeout(unauth.authDeadlineTimer);
      this.unauthSockets.delete(ws);

      if (this.activeClient?.ws === ws) {
        this.activeClient = null;
        this.emitStatus();
      }
    });
  }

  private handleUnauthenticatedMessage(ws: WebSocket, parsed: unknown): void {
    const state = this.unauthSockets.get(ws);
    if (!state) {
      ws.close(4001, 'Unauthorized');
      return;
    }

    // Encrypted AUTH_VERIFY completion
    if (isEncryptedFrame(parsed)) {
      const pending = state.pendingAuth;
      if (!pending) {
        this.sendJson(ws, {
          type: 'AUTH_ERROR',
          code: 'UNAUTHENTICATED',
          message: 'Must send AUTH_HELLO before encrypted frames'
        });
        ws.close(4001, 'Unauthenticated');
        return;
      }

      const guard = new ReplayGuard(pending.sessionId, pending.deviceId);
      const inner = decryptFrame<EncryptedInnerPayload>(parsed, pending.aesKey, guard);
      if (
        inner.type !== 'AUTH_VERIFY' ||
        inner.clientNonce !== pending.clientNonce ||
        inner.serverNonce !== pending.serverNonce
      ) {
        ws.close(4001, 'Auth verification failed');
        return;
      }

      if (state.authDeadlineTimer) clearTimeout(state.authDeadlineTimer);
      this.unauthSockets.delete(ws);

      // Replace previous socket if same device reconnected
      if (this.activeClient) {
        try {
          this.activeClient.ws.close(4000, 'Replaced by newer connection');
        } catch {
          // ignore
        }
      }

      const auth: AuthenticatedSocketState = {
        deviceId: pending.deviceId,
        deviceName: inner.deviceName,
        aesKey: pending.aesKey,
        sessionId: pending.sessionId,
        outboundCounter: 0,
        replayGuard: guard,
        lastActivityAt: Date.now()
      };
      this.activeClient = { ws, auth };

      // Update lastSeenAt
      const existing = this.dataStore.getState().pairedDevices.find((d) => d.deviceId === pending.deviceId);
      if (existing) {
        this.dataStore.upsertPairedDevice({
          ...existing,
          deviceName: inner.deviceName || existing.deviceName,
          lastSeenAt: Date.now()
        });
        this.emit('pairedDevicesChanged', this.dataStore.getState().pairedDevices);
      }

      this.sendEncryptedPayload({
        type: 'AUTH_OK',
        pcDeviceName: this.dataStore.getState().settings.pcDeviceName,
        studyState: this.getStudyState()
      });
      this.emitStatus();
      return;
    }

    const msg = parsed as ClientHandshakeMessage;
    switch (msg?.type) {
      case 'PAIR_QR_REQUEST':
        this.handleQrPair(ws, msg);
        return;
      case 'PAIR_MANUAL_HELLO':
        this.handleManualHello(ws, msg);
        return;
      case 'PAIR_MANUAL_VERIFY':
        this.handleManualVerify(ws, msg);
        return;
      case 'AUTH_HELLO':
        this.handleAuthHello(ws, state, msg);
        return;
      default:
        this.sendJson(ws, {
          type: 'AUTH_ERROR',
          code: 'UNAUTHENTICATED',
          message: 'Unpaired or unauthenticated client rejected'
        });
        ws.close(4001, 'Unauthenticated');
    }
  }

  private handleQrPair(ws: WebSocket, msg: Extract<ClientHandshakeMessage, { type: 'PAIR_QR_REQUEST' }>): void {
    const session = this.pairingSession;
    if (!session || Date.now() > session.expiresAt) {
      this.pairingSession = null;
      this.sendJson(ws, { type: 'PAIR_ERROR', code: 'PAIRING_CLOSED', message: 'No active pairing session' });
      ws.close(4003, 'Pairing closed');
      return;
    }

    const expectedBuf = Buffer.from(session.oneTimePairingToken, 'utf8');
    const actualBuf = Buffer.from(String(msg.oneTimePairingToken || ''), 'utf8');
    if (expectedBuf.length !== actualBuf.length || !crypto.timingSafeEqual(expectedBuf, actualBuf)) {
      this.sendJson(ws, { type: 'PAIR_ERROR', code: 'BAD_TOKEN', message: 'Invalid pairing token' });
      ws.close(4003, 'Invalid pairing token');
      return;
    }

    // Consume one-time token immediately
    const token = session.oneTimePairingToken;
    this.pairingSession = null;

    const identity = this.keyStore.loadOrCreateIdentity(() => crypto.randomUUID());
    const { aesKey, pairingMacKey } = deriveKeysFromPair(identity.pcKeyPair.privateKeyB64, msg.phonePublicKey);

    this.persistPairedDevice(msg.deviceId, msg.deviceName, msg.phonePublicKey, aesKey);

    const proof = hmacSha256B64(pairingMacKey, `${token}|${msg.deviceId}`);
    this.sendJson(ws, {
      type: 'PAIR_ACCEPT',
      pcDeviceId: identity.pcDeviceId,
      pcDeviceName: this.dataStore.getState().settings.pcDeviceName,
      pcPublicKey: identity.pcKeyPair.publicKeyB64,
      proof
    });

    void this.getPairingInfo().then((info) => this.emit('pairingChanged', info));
  }

  private handleManualHello(
    ws: WebSocket,
    msg: Extract<ClientHandshakeMessage, { type: 'PAIR_MANUAL_HELLO' }>
  ): void {
    const session = this.pairingSession;
    if (!session || Date.now() > session.expiresAt || session.attemptsRemaining <= 0) {
      this.pairingSession = null;
      this.sendJson(ws, { type: 'PAIR_ERROR', code: 'PAIRING_CLOSED', message: 'Manual pairing unavailable' });
      ws.close(4003, 'Pairing closed');
      return;
    }

    const identity = this.keyStore.loadOrCreateIdentity(() => crypto.randomUUID());
    const challengeNonce = crypto.randomBytes(16).toString('hex');
    session.pendingChallenges.set(msg.deviceId, {
      challengeNonce,
      phonePublicKey: msg.phonePublicKey
    });

    this.sendJson(ws, {
      type: 'PAIR_MANUAL_CHALLENGE',
      pcDeviceId: identity.pcDeviceId,
      pcDeviceName: this.dataStore.getState().settings.pcDeviceName,
      pcPublicKey: identity.pcKeyPair.publicKeyB64,
      challengeNonce
    });
  }

  private handleManualVerify(
    ws: WebSocket,
    msg: Extract<ClientHandshakeMessage, { type: 'PAIR_MANUAL_VERIFY' }>
  ): void {
    const session = this.pairingSession;
    if (!session || Date.now() > session.expiresAt || session.attemptsRemaining <= 0) {
      this.pairingSession = null;
      this.sendJson(ws, { type: 'PAIR_ERROR', code: 'PAIRING_CLOSED', message: 'Manual pairing expired' });
      ws.close(4003, 'Pairing expired');
      return;
    }

    const challenge = session.pendingChallenges.get(msg.deviceId);
    if (!challenge) {
      this.sendJson(ws, { type: 'PAIR_ERROR', code: 'NO_CHALLENGE', message: 'Missing pairing challenge' });
      ws.close(4003, 'Missing challenge');
      return;
    }

    const identity = this.keyStore.loadOrCreateIdentity(() => crypto.randomUUID());
    const { aesKey, pairingMacKey } = deriveKeysFromPair(
      identity.pcKeyPair.privateKeyB64,
      challenge.phonePublicKey
    );

    const expectedProof = hmacSha256B64(
      pairingMacKey,
      `${session.manualCode6}|${challenge.challengeNonce}|${msg.deviceId}`
    );

    if (!constantTimeVerifyB64(expectedProof, msg.proof)) {
      session.attemptsRemaining -= 1;
      if (session.attemptsRemaining <= 0) {
        this.pairingSession = null;
      }
      void this.getPairingInfo().then((info) => this.emit('pairingChanged', info));
      this.sendJson(ws, {
        type: 'PAIR_ERROR',
        code: 'BAD_CODE',
        message: 'Incorrect 6-digit pairing code'
      });
      ws.close(4003, 'Bad pairing code');
      return;
    }

    const code6 = session.manualCode6;
    this.pairingSession = null;
    this.persistPairedDevice(msg.deviceId, msg.deviceName, challenge.phonePublicKey, aesKey);

    const serverProof = hmacSha256B64(
      pairingMacKey,
      `${code6}|${challenge.challengeNonce}|${identity.pcDeviceId}`
    );
    this.sendJson(ws, {
      type: 'PAIR_ACCEPT',
      pcDeviceId: identity.pcDeviceId,
      pcDeviceName: this.dataStore.getState().settings.pcDeviceName,
      pcPublicKey: identity.pcKeyPair.publicKeyB64,
      proof: serverProof
    });

    void this.getPairingInfo().then((info) => this.emit('pairingChanged', info));
  }

  private handleAuthHello(
    ws: WebSocket,
    state: UnauthenticatedSocketState,
    msg: Extract<ClientHandshakeMessage, { type: 'AUTH_HELLO' }>
  ): void {
    const aesKey = this.keyStore.getPairedSecret(msg.deviceId);
    if (!aesKey) {
      this.sendJson(ws, {
        type: 'AUTH_ERROR',
        code: 'UNPAIRED_DEVICE',
        message: 'Device is not paired'
      });
      ws.close(4001, 'Unpaired device');
      return;
    }

    const identity = this.keyStore.loadOrCreateIdentity(() => crypto.randomUUID());
    const serverNonce = crypto.randomBytes(16).toString('hex');
    const sessionId = crypto.randomBytes(16).toString('hex');
    const authTag = hmacSha256B64(
      aesKey,
      `PC-AUTH|${msg.deviceId}|${msg.clientNonce}|${serverNonce}|${sessionId}`
    );

    state.pendingAuth = {
      deviceId: msg.deviceId,
      clientNonce: msg.clientNonce,
      serverNonce,
      sessionId,
      aesKey
    };

    this.sendJson(ws, {
      type: 'AUTH_CHALLENGE',
      pcDeviceId: identity.pcDeviceId,
      serverNonce,
      sessionId,
      authTag
    });
  }

  private handleAuthenticatedMessage(
    ws: WebSocket,
    auth: AuthenticatedSocketState,
    parsed: unknown
  ): void {
    if (!isEncryptedFrame(parsed)) {
      ws.close(4002, 'Plaintext frames forbidden after authentication');
      return;
    }

    const payload = decryptFrame<EncryptedInnerPayload>(parsed, auth.aesKey, auth.replayGuard);
    auth.lastActivityAt = Date.now();

    switch (payload.type) {
      case 'PING':
        this.sendEncryptedPayload({
          type: 'PONG',
          sentAt: payload.sentAt,
          repliedAt: Date.now()
        });
        break;
      case 'PONG':
        break;
      case 'NOTIFICATION':
        this.emit('notificationReceived', payload.notification);
        break;
      case 'TEST_ALERT':
        this.emit('testAlertReceived', payload.message, auth.deviceName);
        break;
      case 'STUDY_STATE':
        this.emit('studyStateReceived', payload.studyState);
        break;
      case 'PHONE_CONTROL_SYNC':
        this.emit('phoneControlReceived', payload.state);
        break;
      case 'UNPAIR':
        this.unpairDevice(auth.deviceId);
        break;
      default:
        break;
    }
  }

  private persistPairedDevice(
    deviceId: string,
    deviceName: string,
    publicKeyB64: string,
    aesKey: Buffer
  ): void {
    this.keyStore.setPairedSecret(deviceId, aesKey.toString('base64'));
    const now = Date.now();
    this.dataStore.upsertPairedDevice({
      deviceId,
      deviceName,
      publicKeyB64,
      pairedAt: now,
      lastSeenAt: now
    });
    this.emit('pairedDevicesChanged', this.dataStore.getState().pairedDevices);
    this.emitStatus();
  }

  private startHeartbeatLoop(): void {
    if (this.heartbeatTimer) clearInterval(this.heartbeatTimer);
    this.heartbeatTimer = setInterval(() => {
      if (!this.activeClient) return;
      const { ws, auth } = this.activeClient;
      if (Date.now() - auth.lastActivityAt > HEARTBEAT_TIMEOUT_MS) {
        ws.close(4008, 'Heartbeat timeout');
        this.activeClient = null;
        this.emitStatus();
        return;
      }
      if (ws.readyState === WebSocket.OPEN) {
        this.sendEncryptedPayload({ type: 'PING', sentAt: Date.now() });
      }
    }, HEARTBEAT_INTERVAL_MS);
  }

  private sendJson(ws: WebSocket, msg: ServerHandshakeMessage): void {
    if (ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify(msg));
    }
  }
}
