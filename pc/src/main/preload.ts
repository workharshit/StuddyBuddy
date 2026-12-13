import { contextBridge, ipcRenderer } from 'electron';
import {
  AppSettings,
  DashboardSnapshot,
  ForwardedNotification,
  ShortVideoRules,
  StudyProfile,
  StudyProfileId,
  StudySchedule
} from '../shared/types';

export interface StudyBuddyApi {
  getSnapshot: () => Promise<DashboardSnapshot>;
  startPairing: () => Promise<void>;
  cancelPairing: () => Promise<void>;
  unpairDevice: (deviceId: string) => Promise<void>;
  updateSettings: (patch: Partial<AppSettings>) => Promise<void>;
  startStudySession: (profileId: StudyProfileId, durationMinutes?: number) => Promise<void>;
  stopStudySession: () => Promise<void>;
  saveProfile: (profile: StudyProfile) => Promise<void>;
  saveSchedules: (schedules: StudySchedule[]) => Promise<void>;
  clearNotifications: () => Promise<void>;
  sendTestPing: () => Promise<boolean>;
  refreshAdapters: () => Promise<void>;
  copyText: (text: string) => Promise<void>;
  setPhoneShortVideoRules: (rules: ShortVideoRules) => Promise<boolean>;
  setPhoneAppBlocked: (packageName: string, appName: string, blocked: boolean) => Promise<boolean>;
  tempUnlockPhoneApp: (packageName: string, durationMinutes: number) => Promise<boolean>;
  onSnapshot: (cb: (snapshot: DashboardSnapshot) => void) => () => void;
  onUrgentChime: (cb: (notif: ForwardedNotification) => void) => () => void;
  onNormalChime: (cb: (notif: ForwardedNotification) => void) => () => void;
}

const api: StudyBuddyApi = {
  getSnapshot: () => ipcRenderer.invoke('studybuddy:get-snapshot'),
  startPairing: () => ipcRenderer.invoke('studybuddy:start-pairing'),
  cancelPairing: () => ipcRenderer.invoke('studybuddy:cancel-pairing'),
  unpairDevice: (deviceId) => ipcRenderer.invoke('studybuddy:unpair-device', deviceId),
  updateSettings: (patch) => ipcRenderer.invoke('studybuddy:update-settings', patch),
  startStudySession: (profileId, durationMinutes) =>
    ipcRenderer.invoke('studybuddy:start-study', profileId, durationMinutes),
  stopStudySession: () => ipcRenderer.invoke('studybuddy:stop-study'),
  saveProfile: (profile) => ipcRenderer.invoke('studybuddy:save-profile', profile),
  saveSchedules: (schedules) => ipcRenderer.invoke('studybuddy:save-schedules', schedules),
  clearNotifications: () => ipcRenderer.invoke('studybuddy:clear-notifications'),
  sendTestPing: () => ipcRenderer.invoke('studybuddy:send-test-ping'),
  refreshAdapters: () => ipcRenderer.invoke('studybuddy:refresh-adapters'),
  copyText: (text) => ipcRenderer.invoke('studybuddy:copy-text', text),
  setPhoneShortVideoRules: (rules) => ipcRenderer.invoke('studybuddy:set-short-video-rules', rules),
  setPhoneAppBlocked: (packageName, appName, blocked) =>
    ipcRenderer.invoke('studybuddy:set-phone-app-blocked', packageName, appName, blocked),
  tempUnlockPhoneApp: (packageName, durationMinutes) =>
    ipcRenderer.invoke('studybuddy:temp-unlock-phone-app', packageName, durationMinutes),
  onSnapshot: (cb) => {
    const listener = (_: unknown, snapshot: DashboardSnapshot) => cb(snapshot);
    ipcRenderer.on('studybuddy:snapshot', listener);
    return () => ipcRenderer.removeListener('studybuddy:snapshot', listener);
  },
  onUrgentChime: (cb) => {
    const listener = (_: unknown, notif: ForwardedNotification) => cb(notif);
    ipcRenderer.on('studybuddy:urgent-chime', listener);
    return () => ipcRenderer.removeListener('studybuddy:urgent-chime', listener);
  },
  onNormalChime: (cb) => {
    const listener = (_: unknown, notif: ForwardedNotification) => cb(notif);
    ipcRenderer.on('studybuddy:normal-chime', listener);
    return () => ipcRenderer.removeListener('studybuddy:normal-chime', listener);
  }
};

contextBridge.exposeInMainWorld('studyBuddy', api);
