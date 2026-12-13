import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {
  AppSettings,
  ForwardedNotification,
  PairedDeviceInfo,
  StudyProfile,
  StudySchedule
} from '../shared/types';
import { DEFAULT_WS_PORT } from './network';

export interface PersistedAppState {
  settings: AppSettings;
  pairedDevices: PairedDeviceInfo[];
  profiles: StudyProfile[];
  schedules: StudySchedule[];
  notifications: ForwardedNotification[];
}

export function createDefaultProfiles(): StudyProfile[] {
  return [
    {
      id: 'exam',
      name: 'Exam Mode',
      defaultDurationMinutes: 90,
      blockedDomains: [
        'youtube.com',
        'www.youtube.com',
        'reddit.com',
        'www.reddit.com',
        'instagram.com',
        'www.instagram.com',
        'x.com',
        'twitter.com',
        'tiktok.com',
        'netflix.com',
        'twitch.tv',
        'discord.com'
      ],
      blockedProcesses: ['Discord.exe', 'steam.exe', 'EpicGamesLauncher.exe', 'Spotify.exe'],
      blockWebsites: true,
      blockApps: true,
      autoCloseBlockedApps: true
    },
    {
      id: 'normal',
      name: 'Normal Study',
      defaultDurationMinutes: 50,
      blockedDomains: [
        'youtube.com',
        'www.youtube.com',
        'reddit.com',
        'www.reddit.com',
        'instagram.com',
        'www.instagram.com',
        'x.com',
        'tiktok.com'
      ],
      blockedProcesses: ['Discord.exe', 'steam.exe'],
      blockWebsites: true,
      blockApps: true,
      autoCloseBlockedApps: false
    },
    {
      id: 'weekend',
      name: 'Weekend Light',
      defaultDurationMinutes: 45,
      blockedDomains: ['instagram.com', 'www.instagram.com', 'tiktok.com', 'x.com'],
      blockedProcesses: ['steam.exe'],
      blockWebsites: true,
      blockApps: false,
      autoCloseBlockedApps: false
    }
  ];
}

export function createDefaultSchedules(): StudySchedule[] {
  return [
    {
      id: 'sched-weekdays-evening',
      label: 'Weekdays Evening Study',
      profileId: 'normal',
      daysOfWeek: [1, 2, 3, 4, 5],
      startTime: '18:00',
      endTime: '21:00',
      enabled: false
    }
  ];
}

export function createDefaultState(): PersistedAppState {
  return {
    settings: {
      port: DEFAULT_WS_PORT,
      selectedIp: null,
      pcDeviceName: os.hostname() || 'StudyBuddy-PC',
      soundEnabled: true,
      desktopNotificationsEnabled: true,
      minimizeToTray: true,
      syncStudyModeWithPhone: true
    },
    pairedDevices: [],
    profiles: createDefaultProfiles(),
    schedules: createDefaultSchedules(),
    notifications: []
  };
}

export class LocalDataStore {
  private readonly filePath: string;
  private state: PersistedAppState;

  constructor(storageDir: string) {
    fs.mkdirSync(storageDir, { recursive: true });
    this.filePath = path.join(storageDir, 'studybuddy-state.json');
    this.state = this.load();
  }

  private load(): PersistedAppState {
    if (!fs.existsSync(this.filePath)) {
      const defaults = createDefaultState();
      this.write(defaults);
      return defaults;
    }
    try {
      const raw = fs.readFileSync(this.filePath, 'utf8');
      const parsed = JSON.parse(raw) as Partial<PersistedAppState>;
      const defaults = createDefaultState();
      return {
        settings: { ...defaults.settings, ...(parsed.settings ?? {}) },
        pairedDevices: parsed.pairedDevices ?? [],
        profiles: parsed.profiles?.length ? parsed.profiles : defaults.profiles,
        schedules: parsed.schedules ?? defaults.schedules,
        notifications: parsed.notifications ?? []
      };
    } catch {
      return createDefaultState();
    }
  }

  private write(next: PersistedAppState): void {
    fs.writeFileSync(this.filePath, JSON.stringify(next, null, 2), 'utf8');
  }

  getState(): PersistedAppState {
    return this.state;
  }

  update(mutator: (draft: PersistedAppState) => void): PersistedAppState {
    mutator(this.state);
    this.write(this.state);
    return this.state;
  }

  addNotification(notif: ForwardedNotification): void {
    this.update((draft) => {
      draft.notifications = [notif, ...draft.notifications].slice(0, 300);
    });
  }

  clearNotifications(): void {
    this.update((draft) => {
      draft.notifications = [];
    });
  }

  upsertPairedDevice(device: PairedDeviceInfo): void {
    this.update((draft) => {
      const idx = draft.pairedDevices.findIndex((d) => d.deviceId === device.deviceId);
      if (idx >= 0) {
        draft.pairedDevices[idx] = device;
      } else {
        draft.pairedDevices.push(device);
      }
    });
  }

  removePairedDevice(deviceId: string): void {
    this.update((draft) => {
      draft.pairedDevices = draft.pairedDevices.filter((d) => d.deviceId !== deviceId);
    });
  }
}
