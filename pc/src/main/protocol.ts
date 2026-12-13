import { EncryptedFrame } from './crypto';
import {
  ForwardedNotification,
  PhoneControlState,
  ShortVideoRules,
  StudyState
} from '../shared/types';

export type ClientHandshakeMessage =
  | {
      type: 'PAIR_QR_REQUEST';
      deviceId: string;
      deviceName: string;
      phonePublicKey: string;
      oneTimePairingToken: string;
      ts: number;
    }
  | {
      type: 'PAIR_MANUAL_HELLO';
      deviceId: string;
      deviceName: string;
      phonePublicKey: string;
      ts: number;
    }
  | {
      type: 'PAIR_MANUAL_VERIFY';
      deviceId: string;
      deviceName: string;
      phonePublicKey: string;
      proof: string;
      ts: number;
    }
  | {
      type: 'AUTH_HELLO';
      deviceId: string;
      clientNonce: string;
      ts: number;
    };

export type ServerHandshakeMessage =
  | {
      type: 'PAIR_MANUAL_CHALLENGE';
      pcDeviceId: string;
      pcDeviceName: string;
      pcPublicKey: string;
      challengeNonce: string;
    }
  | {
      type: 'PAIR_ACCEPT';
      pcDeviceId: string;
      pcDeviceName: string;
      pcPublicKey: string;
      proof: string;
    }
  | {
      type: 'PAIR_ERROR';
      code: string;
      message: string;
    }
  | {
      type: 'AUTH_CHALLENGE';
      pcDeviceId: string;
      serverNonce: string;
      sessionId: string;
      authTag: string;
    }
  | {
      type: 'AUTH_ERROR';
      code: string;
      message: string;
    };

export type EncryptedInnerPayload =
  | {
      type: 'AUTH_VERIFY';
      clientNonce: string;
      serverNonce: string;
      deviceName: string;
    }
  | {
      type: 'AUTH_OK';
      pcDeviceName: string;
      studyState: StudyState;
    }
  | {
      type: 'PING';
      sentAt: number;
    }
  | {
      type: 'PONG';
      sentAt: number;
      repliedAt: number;
    }
  | {
      type: 'NOTIFICATION';
      notification: ForwardedNotification;
    }
  | {
      type: 'TEST_ALERT';
      message: string;
      sentAt: number;
    }
  | {
      type: 'STUDY_STATE';
      studyState: StudyState;
    }
  | {
      type: 'PHONE_CONTROL_SYNC';
      state: PhoneControlState;
    }
  | {
      type: 'SET_SHORT_VIDEO_RULES';
      rules: ShortVideoRules;
    }
  | {
      type: 'SET_APP_BLOCKED';
      packageName: string;
      appName: string;
      blocked: boolean;
    }
  | {
      type: 'TEMP_APP_UNLOCK';
      packageName: string;
      durationMinutes: number; // 0 = lock immediately
    }
  | {
      type: 'UNPAIR';
      reason: string;
    };

export type WireMessage = ClientHandshakeMessage | ServerHandshakeMessage | EncryptedFrame;

export function isEncryptedFrame(msg: unknown): msg is EncryptedFrame {
  if (!msg || typeof msg !== 'object') return false;
  const obj = msg as Record<string, unknown>;
  return (
    obj.v === 1 &&
    obj.type === 'ENC' &&
    typeof obj.senderId === 'string' &&
    typeof obj.sessionId === 'string' &&
    typeof obj.counter === 'number' &&
    typeof obj.ts === 'number' &&
    typeof obj.nonce === 'string' &&
    typeof obj.ciphertext === 'string'
  );
}
