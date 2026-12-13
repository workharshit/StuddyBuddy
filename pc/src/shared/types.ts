export type ConnectionStatus = 'connected' | 'searching' | 'disconnected';

export type NotificationCategory = 'whatsapp' | 'call' | 'missed_call' | 'sms' | 'test' | 'other';

export interface ForwardedNotification {
  id: string;
  packageName: string;
  appName: string;
  title: string;
  text: string;
  sender: string;
  category: NotificationCategory;
  timestamp: number;
  urgent: boolean;
  urgentReason?: string;
}

export type StudyProfileId = 'exam' | 'normal' | 'weekend';

export interface StudyProfile {
  id: StudyProfileId;
  name: string;
  defaultDurationMinutes: number;
  blockedDomains: string[];
  blockedProcesses: string[];
  blockWebsites: boolean;
  blockApps: boolean;
  autoCloseBlockedApps: boolean;
}

export interface StudySchedule {
  id: string;
  label: string;
  profileId: StudyProfileId;
  daysOfWeek: number[]; // 0 = Sun, 1 = Mon, ... 6 = Sat
  startTime: string;    // "HH:mm"
  endTime: string;      // "HH:mm"
  enabled: boolean;
}

export interface StudyState {
  active: boolean;
  profileId: StudyProfileId;
  profileName: string;
  startedAt: number | null;
  endsAt: number | null;
  remainingMinutes: number;
  blockedCountPhone: number;
  blockedCountPc: number;
  updatedAt: number;
}

export interface NetworkAdapterInfo {
  name: string;
  address: string;
  netmask: string;
  isLikelyVirtual: boolean;
  isLikelyHotspot: boolean;
}

export interface PairingQrPayload {
  pcIp: string;
  port: number;
  pcPublicKey: string;
  oneTimePairingToken: string;
  deviceId: string;
  deviceName: string;
}

export interface PairingSessionInfo {
  active: boolean;
  qrPayload: PairingQrPayload | null;
  qrDataUrl: string | null;
  manualCode6: string | null;
  expiresAt: number | null;
  attemptsRemaining: number;
}

export interface PairedDeviceInfo {
  deviceId: string;
  deviceName: string;
  publicKeyB64: string;
  pairedAt: number;
  lastSeenAt: number;
}

export interface AppSettings {
  port: number;
  selectedIp: string | null;
  pcDeviceName: string;
  soundEnabled: boolean;
  desktopNotificationsEnabled: boolean;
  minimizeToTray: boolean;
  syncStudyModeWithPhone: boolean;
}

export interface BlockerStatus {
  hostsBlockActive: boolean;
  hostsError: string | null;
  lastBlockedProcess: string | null;
  blockedEventsCount: number;
}

export interface PhoneAppRule {
  packageName: string;
  appName: string;
  blocked: boolean;
  tempUnlockUntil: number | null;
}

export interface ShortVideoRules {
  blockInstagramReels: boolean;
  blockYoutubeShorts: boolean;
  blockSnapchatSpotlight: boolean;
  shortFormAlwaysOn: boolean;
}

export interface PhoneControlState {
  apps: PhoneAppRule[];
  shortVideo: ShortVideoRules;
  updatedAt: number;
}

export interface DashboardSnapshot {
  connectionStatus: ConnectionStatus;
  connectedDeviceName: string | null;
  pairedDevices: PairedDeviceInfo[];
  adapters: NetworkAdapterInfo[];
  pairing: PairingSessionInfo;
  settings: AppSettings;
  studyState: StudyState;
  profiles: StudyProfile[];
  schedules: StudySchedule[];
  notifications: ForwardedNotification[];
  blockerStatus: BlockerStatus;
  firewallRuleCommand: string;
  phoneControl: PhoneControlState | null;
}
