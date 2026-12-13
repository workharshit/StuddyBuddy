import crypto from 'node:crypto';
import path from 'node:path';
import {
  app,
  BrowserWindow,
  clipboard,
  ipcMain,
  Menu,
  nativeImage,
  Notification,
  Tray
} from 'electron';
import {
  AppSettings,
  DashboardSnapshot,
  ForwardedNotification,
  PhoneControlState,
  ShortVideoRules,
  StudyProfile,
  StudyProfileId,
  StudySchedule
} from '../shared/types';
import { PcDistractionBlocker } from './blocker';
import { createElectronSafeStorageVault, KeyStore } from './keyStore';
import {
  getWindowsFirewallCommand,
  listLanAdapters,
  MdnsBroadcaster,
  pickPreferredLanIp
} from './network';
import { LocalDataStore } from './store';
import { StudyManager } from './studyManager';
import { StudyBuddyWsServer } from './wsServer';

let mainWindow: BrowserWindow | null = null;
let tray: Tray | null = null;
let isQuitting = false;

let dataStore: LocalDataStore;
let keyStore: KeyStore;
let blocker: PcDistractionBlocker;
let studyManager: StudyManager;
let wsServer: StudyBuddyWsServer;
let mdns: MdnsBroadcaster;
let latestPhoneControl: PhoneControlState | null = null;

function createTrayIcon(): Electron.NativeImage {
  // 16x16 minimal crisp indigo/emerald SVG icon rendered inline (no external asset needed)
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 16 16">
    <rect width="16" height="16" rx="4" fill="#3b82f6"/>
    <path d="M4.5 8.2L7 10.7L11.5 5.5" stroke="#ffffff" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
  </svg>`;
  return nativeImage.createFromDataURL(
    `data:image/svg+xml;base64,${Buffer.from(svg, 'utf8').toString('base64')}`
  );
}

async function buildSnapshot(): Promise<DashboardSnapshot> {
  const state = dataStore.getState();
  const adapters = listLanAdapters();
  const pairing = await wsServer.getPairingInfo();
  return {
    connectionStatus: wsServer.getConnectionStatus(),
    connectedDeviceName: wsServer.getConnectedDeviceName(),
    pairedDevices: state.pairedDevices,
    adapters,
    pairing,
    settings: state.settings,
    studyState: studyManager.getState(),
    profiles: state.profiles,
    schedules: state.schedules,
    notifications: state.notifications,
    blockerStatus: blocker.getStatus(),
    firewallRuleCommand: getWindowsFirewallCommand(state.settings.port),
    phoneControl: latestPhoneControl
  };
}

async function broadcastSnapshot(): Promise<void> {
  if (!mainWindow || mainWindow.isDestroyed()) return;
  const snapshot = await buildSnapshot();
  mainWindow.webContents.send('studybuddy:snapshot', snapshot);
  updateTrayMenu();
}

function updateTrayMenu(): void {
  if (!tray) return;
  const status = wsServer.getConnectionStatus();
  const study = studyManager.getState();
  const menu = Menu.buildFromTemplate([
    { label: `StudyBuddy (${status})`, enabled: false },
    {
      label: study.active
        ? `Stop Study Mode (${study.remainingMinutes}m left)`
        : 'Start Normal Study (50m)',
      click: () => {
        if (study.active) {
          studyManager.stopSession();
        } else {
          studyManager.startSession('normal');
        }
      }
    },
    { type: 'separator' },
    {
      label: 'Open StudyBuddy',
      click: () => {
        mainWindow?.show();
        mainWindow?.focus();
      }
    },
    {
      label: 'Quit',
      click: () => {
        isQuitting = true;
        app.quit();
      }
    }
  ]);
  tray.setContextMenu(menu);
  tray.setToolTip(
    `StudyBuddy • ${status}${study.active ? ` • Focus (${study.remainingMinutes}m)` : ''}`
  );
}

function showDesktopAlert(notif: ForwardedNotification): void {
  const settings = dataStore.getState().settings;
  if (settings.desktopNotificationsEnabled && Notification.isSupported()) {
    const prefix = notif.urgent ? '🚨 URGENT: ' : '';
    const osNotif = new Notification({
      title: `${prefix}${notif.appName} • ${notif.sender || notif.title}`,
      body: notif.text || notif.title,
      urgency: notif.urgent ? 'critical' : 'normal'
    });
    osNotif.on('click', () => {
      mainWindow?.show();
      mainWindow?.focus();
    });
    osNotif.show();
  }

  if (settings.soundEnabled && mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send(
      notif.urgent ? 'studybuddy:urgent-chime' : 'studybuddy:normal-chime',
      notif
    );
  }

  if (notif.urgent && mainWindow && !mainWindow.isDestroyed()) {
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.show();
  }
}

async function startNetworking(): Promise<void> {
  const settings = dataStore.getState().settings;
  const identity = keyStore.loadOrCreateIdentity(() => crypto.randomUUID());
  const actualPort = await wsServer.start(settings.port);
  mdns.start({
    port: actualPort,
    pcDeviceId: identity.pcDeviceId,
    pcName: settings.pcDeviceName
  });
}

function createWindow(): void {
  mainWindow = new BrowserWindow({
    width: 1120,
    height: 760,
    minWidth: 920,
    minHeight: 620,
    title: 'StudyBuddy',
    backgroundColor: '#0b1020',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false
    }
  });

  if (process.env.VITE_DEV_SERVER_URL) {
    void mainWindow.loadURL(process.env.VITE_DEV_SERVER_URL);
  } else {
    void mainWindow.loadFile(path.join(__dirname, '..', '..', 'dist-renderer', 'index.html'));
  }

  mainWindow.on('close', (e) => {
    if (!isQuitting && dataStore.getState().settings.minimizeToTray) {
      e.preventDefault();
      mainWindow?.hide();
    }
  });
}

function registerIpc(): void {
  ipcMain.handle('studybuddy:get-snapshot', () => buildSnapshot());
  ipcMain.handle('studybuddy:start-pairing', async () => {
    await wsServer.startPairingSession();
    await broadcastSnapshot();
  });
  ipcMain.handle('studybuddy:cancel-pairing', async () => {
    wsServer.cancelPairingSession();
    await broadcastSnapshot();
  });
  ipcMain.handle('studybuddy:unpair-device', async (_, deviceId: string) => {
    wsServer.unpairDevice(deviceId);
    await broadcastSnapshot();
  });
  ipcMain.handle('studybuddy:update-settings', async (_, patch: Partial<AppSettings>) => {
    const prevPort = dataStore.getState().settings.port;
    dataStore.update((draft) => {
      draft.settings = { ...draft.settings, ...patch };
    });
    if (patch.port && patch.port !== prevPort) {
      await startNetworking();
    }
    await broadcastSnapshot();
  });
  ipcMain.handle(
    'studybuddy:start-study',
    async (_, profileId: StudyProfileId, durationMinutes?: number) => {
      studyManager.startSession(profileId, durationMinutes);
      await broadcastSnapshot();
    }
  );
  ipcMain.handle('studybuddy:stop-study', async () => {
    studyManager.stopSession();
    await broadcastSnapshot();
  });
  ipcMain.handle('studybuddy:save-profile', async (_, profile: StudyProfile) => {
    dataStore.update((draft) => {
      const idx = draft.profiles.findIndex((p) => p.id === profile.id);
      if (idx >= 0) draft.profiles[idx] = profile;
      else draft.profiles.push(profile);
    });
    await broadcastSnapshot();
  });
  ipcMain.handle('studybuddy:save-schedules', async (_, schedules: StudySchedule[]) => {
    dataStore.update((draft) => {
      draft.schedules = schedules;
    });
    await broadcastSnapshot();
  });
  ipcMain.handle('studybuddy:clear-notifications', async () => {
    dataStore.clearNotifications();
    await broadcastSnapshot();
  });
  ipcMain.handle('studybuddy:send-test-ping', () => {
    return wsServer.sendEncryptedPayload({
      type: 'TEST_ALERT',
      message: 'Test alert from PC StudyBuddy',
      sentAt: Date.now()
    });
  });
  ipcMain.handle('studybuddy:refresh-adapters', () => broadcastSnapshot());
  ipcMain.handle('studybuddy:copy-text', (_, text: string) => {
    clipboard.writeText(text);
  });
  ipcMain.handle('studybuddy:set-short-video-rules', (_, rules: ShortVideoRules) => {
    return wsServer.sendEncryptedPayload({ type: 'SET_SHORT_VIDEO_RULES', rules });
  });
  ipcMain.handle(
    'studybuddy:set-phone-app-blocked',
    (_, packageName: string, appName: string, blocked: boolean) => {
      return wsServer.sendEncryptedPayload({
        type: 'SET_APP_BLOCKED',
        packageName,
        appName,
        blocked
      });
    }
  );
  ipcMain.handle(
    'studybuddy:temp-unlock-phone-app',
    (_, packageName: string, durationMinutes: number) => {
      return wsServer.sendEncryptedPayload({
        type: 'TEMP_APP_UNLOCK',
        packageName,
        durationMinutes
      });
    }
  );
}

if (process.platform === 'win32') {
  app.setAppUserModelId('StudyBuddy.Desktop');
}

app.whenReady().then(async () => {
  const userDataDir = app.getPath('userData');
  dataStore = new LocalDataStore(userDataDir);
  keyStore = new KeyStore(userDataDir, createElectronSafeStorageVault());
  blocker = new PcDistractionBlocker();
  studyManager = new StudyManager(dataStore, blocker);
  mdns = new MdnsBroadcaster();

  wsServer = new StudyBuddyWsServer(
    keyStore,
    dataStore,
    () => pickPreferredLanIp(listLanAdapters(), dataStore.getState().settings.selectedIp),
    () => studyManager.getState()
  );

  wsServer.on('statusChanged', () => void broadcastSnapshot());
  wsServer.on('pairedDevicesChanged', () => void broadcastSnapshot());
  wsServer.on('pairingChanged', () => void broadcastSnapshot());
  wsServer.on('notificationReceived', (notif) => {
    dataStore.addNotification(notif);
    showDesktopAlert(notif);
    void broadcastSnapshot();
  });
  wsServer.on('testAlertReceived', (message, senderName) => {
    const testNotif: ForwardedNotification = {
      id: `test-${Date.now()}`,
      packageName: 'com.studybuddy.app',
      appName: 'StudyBuddy',
      title: `Test from ${senderName}`,
      text: message,
      sender: senderName,
      category: 'test',
      timestamp: Date.now(),
      urgent: false
    };
    dataStore.addNotification(testNotif);
    showDesktopAlert(testNotif);
    void broadcastSnapshot();
  });
  wsServer.on('studyStateReceived', (remoteState) => {
    if (dataStore.getState().settings.syncStudyModeWithPhone) {
      studyManager.applyRemoteStudyState(remoteState);
      void broadcastSnapshot();
    }
  });
  wsServer.on('phoneControlReceived', (state) => {
    latestPhoneControl = state;
    void broadcastSnapshot();
  });
  wsServer.on('statusChanged', (status) => {
    if (status !== 'connected') {
      latestPhoneControl = null;
    }
  });

  studyManager.on('stateChanged', (nextState) => {
    if (dataStore.getState().settings.syncStudyModeWithPhone) {
      wsServer.sendEncryptedPayload({ type: 'STUDY_STATE', studyState: nextState });
    }
    void broadcastSnapshot();
  });
  studyManager.on('distractionDetected', (processName, closed) => {
    if (Notification.isSupported()) {
      new Notification({
        title: 'StudyBuddy Focus Guard',
        body: closed
          ? `Closed distracting app: ${processName}. Back to study!`
          : `Distracting app open: ${processName}. Focus session active!`
      }).show();
    }
  });

  registerIpc();
  await startNetworking();
  studyManager.startLoop();

  tray = new Tray(createTrayIcon());
  updateTrayMenu();
  tray.on('double-click', () => {
    mainWindow?.show();
    mainWindow?.focus();
  });

  createWindow();
});

app.on('before-quit', () => {
  isQuitting = true;
  studyManager?.stopLoop();
  wsServer?.stop();
  mdns?.stop();
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin' && !dataStore?.getState().settings.minimizeToTray) {
    app.quit();
  }
});
