import React, { useEffect, useState } from 'react';
import {
  Bell,
  Copy,
  HelpCircle,
  Lock,
  Play,
  QrCode,
  RefreshCw,
  Shield,
  Smartphone,
  Square,
  Trash2,
  Wifi
} from 'lucide-react';
import {
  DashboardSnapshot,
  StudyProfile,
  StudyProfileId,
  StudySchedule
} from '../shared/types';
import type { StudyBuddyApi } from '../main/preload';
import { playAlertChime } from './utils/audio';

declare global {
  interface Window {
    studyBuddy: StudyBuddyApi;
  }
}

type Tab = 'dashboard' | 'pair' | 'phone' | 'blocker' | 'troubleshooting';

const DAY_LABELS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

export default function App() {
  const [tab, setTab] = useState<Tab>('dashboard');
  const [snapshot, setSnapshot] = useState<DashboardSnapshot | null>(null);
  const [customMinutes, setCustomMinutes] = useState<number>(50);
  const [selectedProfileId, setSelectedProfileId] = useState<StudyProfileId>('normal');
  const [copiedMsg, setCopiedMsg] = useState<string | null>(null);

  useEffect(() => {
    void window.studyBuddy.getSnapshot().then(setSnapshot);
    const unsubSnap = window.studyBuddy.onSnapshot(setSnapshot);
    const unsubUrgent = window.studyBuddy.onUrgentChime(() => playAlertChime(true));
    const unsubNormal = window.studyBuddy.onNormalChime(() => playAlertChime(false));
    return () => {
      unsubSnap();
      unsubUrgent();
      unsubNormal();
    };
  }, []);

  if (!snapshot) {
    return (
      <div className="main">
        <p className="muted">Starting StudyBuddy local P2P server...</p>
      </div>
    );
  }

  const copyWithFeedback = async (text: string, label: string) => {
    await window.studyBuddy.copyText(text);
    setCopiedMsg(label);
    setTimeout(() => setCopiedMsg(null), 2000);
  };

  const activeProfile =
    snapshot.profiles.find((p) => p.id === selectedProfileId) ?? snapshot.profiles[0];

  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-icon">
            <Shield size={19} color="#ffffff" />
          </div>
          <div>
            <div className="brand-title">StudyBuddy</div>
            <div className="brand-sub">Offline Peer-to-Peer</div>
          </div>
        </div>

        <nav className="nav">
          <button
            className={`nav-btn ${tab === 'dashboard' ? 'active' : ''}`}
            onClick={() => setTab('dashboard')}
          >
            <Bell size={16} /> Focus & Alerts
          </button>
          <button
            className={`nav-btn ${tab === 'pair' ? 'active' : ''}`}
            onClick={() => setTab('pair')}
          >
            <QrCode size={16} /> Pair Phone
          </button>
          <button
            className={`nav-btn ${tab === 'phone' ? 'active' : ''}`}
            onClick={() => setTab('phone')}
          >
            <Smartphone size={16} /> Phone Controls
          </button>
          <button
            className={`nav-btn ${tab === 'blocker' ? 'active' : ''}`}
            onClick={() => setTab('blocker')}
          >
            <Lock size={16} /> PC Distraction Guard
          </button>
          <button
            className={`nav-btn ${tab === 'troubleshooting' ? 'active' : ''}`}
            onClick={() => setTab('troubleshooting')}
          >
            <HelpCircle size={16} /> Network Guide
          </button>
        </nav>

        <div className="sidebar-footer">
          <div className="muted" style={{ fontSize: 11.5 }}>Local WebSocket</div>
          <div style={{ fontWeight: 700, fontSize: 15, fontVariantNumeric: 'tabular-nums' }}>
            Port {snapshot.settings.port}
          </div>
          <div className="muted" style={{ marginTop: 6, fontSize: 11.5 }}>
            mDNS: <code>_focusbridge._tcp</code>
          </div>
        </div>
      </aside>

      <main className="main">
        <header className="header">
          <div>
            <h1 className="page-title">
              {tab === 'dashboard' && 'Focus & Alerts'}
              {tab === 'pair' && 'Pair Your Phone'}
              {tab === 'phone' && 'Remote Phone App & Reels Control'}
              {tab === 'blocker' && 'PC Distraction Guard'}
              {tab === 'troubleshooting' && 'LAN & Firewall Guide'}
            </h1>
            <div className="page-subtitle">
              Zero cloud, zero accounts — AES-256-GCM encrypted directly over local Wi-Fi or hotspot.
            </div>
          </div>
          <div className="status-pill">
            <span className={`dot ${snapshot.connectionStatus}`} />
            <span style={{ textTransform: 'capitalize' }}>{snapshot.connectionStatus}</span>
            {snapshot.connectedDeviceName && (
              <span className="muted">• {snapshot.connectedDeviceName}</span>
            )}
          </div>
        </header>

        {snapshot.studyState.active && (
          <div className="focus-hero">
            <div>
              <div style={{ fontWeight: 700, fontSize: 17, letterSpacing: '-0.02em' }}>
                {snapshot.studyState.profileName} — {snapshot.studyState.remainingMinutes} min remaining
              </div>
              <div className="muted" style={{ marginTop: 3 }}>
                Blocked on Phone: {snapshot.studyState.blockedCountPhone} • Blocked on PC:{' '}
                {snapshot.studyState.blockedCountPc}
                {snapshot.blockerStatus.hostsBlockActive ? ' • Website Guard Active' : ''}
              </div>
            </div>
            <button className="btn danger" onClick={() => void window.studyBuddy.stopStudySession()}>
              <Square size={14} /> End Focus
            </button>
          </div>
        )}

        {snapshot.blockerStatus.hostsError && (
          <div className="card" style={{ borderColor: 'rgba(255,159,10,0.45)', marginBottom: 18 }}>
            <strong style={{ color: '#ff9f0a' }}>Website Blocker Permission:</strong>{' '}
            <span className="muted">{snapshot.blockerStatus.hostsError}</span>
          </div>
        )}

        {tab === 'dashboard' && (
          <div className="grid-2">
            <section className="card">
              <h3 className="card-title">Study Session</h3>
              <p className="muted" style={{ marginBottom: 14 }}>
                Start a synchronized focus timer on both your PC and paired phone.
              </p>
              <div className="row" style={{ marginBottom: 14 }}>
                <select
                  className="select"
                  style={{ flex: 1 }}
                  value={selectedProfileId}
                  onChange={(e) => {
                    const id = e.target.value as StudyProfileId;
                    setSelectedProfileId(id);
                    const p = snapshot.profiles.find((x) => x.id === id);
                    if (p) setCustomMinutes(p.defaultDurationMinutes);
                  }}
                >
                  {snapshot.profiles.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.name} ({p.defaultDurationMinutes} min)
                    </option>
                  ))}
                </select>
                <input
                  className="input"
                  type="number"
                  min={1}
                  max={480}
                  style={{ width: 86, textAlign: 'center', fontVariantNumeric: 'tabular-nums' }}
                  value={customMinutes}
                  onChange={(e) => setCustomMinutes(Number(e.target.value) || 25)}
                />
                <span className="muted">min</span>
              </div>
              <div className="row" style={{ marginBottom: 16 }}>
                {!snapshot.studyState.active ? (
                  <button
                    className="btn primary"
                    onClick={() =>
                      void window.studyBuddy.startStudySession(selectedProfileId, customMinutes)
                    }
                  >
                    <Play size={14} /> Start Focus
                  </button>
                ) : (
                  <button
                    className="btn danger"
                    onClick={() => void window.studyBuddy.stopStudySession()}
                  >
                    <Square size={14} /> End Focus
                  </button>
                )}
                <button
                  className="btn"
                  onClick={() => void window.studyBuddy.sendTestPing()}
                  disabled={snapshot.connectionStatus !== 'connected'}
                >
                  Ping Phone
                </button>
              </div>
              <div>
                <label className="toggle-row">
                  <span>Play local alert chime</span>
                  <input
                    type="checkbox"
                    checked={snapshot.settings.soundEnabled}
                    onChange={(e) =>
                      void window.studyBuddy.updateSettings({ soundEnabled: e.target.checked })
                    }
                  />
                </label>
                <label className="toggle-row">
                  <span>Desktop toast notifications</span>
                  <input
                    type="checkbox"
                    checked={snapshot.settings.desktopNotificationsEnabled}
                    onChange={(e) =>
                      void window.studyBuddy.updateSettings({
                        desktopNotificationsEnabled: e.target.checked
                      })
                    }
                  />
                </label>
                <label className="toggle-row">
                  <span>Sync Study Mode with phone</span>
                  <input
                    type="checkbox"
                    checked={snapshot.settings.syncStudyModeWithPhone}
                    onChange={(e) =>
                      void window.studyBuddy.updateSettings({
                        syncStudyModeWithPhone: e.target.checked
                      })
                    }
                  />
                </label>
              </div>
            </section>

            <section className="card">
              <div className="row" style={{ justifyContent: 'space-between', marginBottom: 12 }}>
                <h3 className="card-title" style={{ margin: 0 }}>
                  Forwarded Alerts ({snapshot.notifications.length})
                </h3>
                <button
                  className="btn"
                  onClick={() => void window.studyBuddy.clearNotifications()}
                >
                  <Trash2 size={14} /> Clear
                </button>
              </div>
              {snapshot.notifications.length === 0 ? (
                <p className="muted">
                  Only whitelisted family calls, WhatsApp messages, and repeat callers will appear
                  here while your phone stays silent on DND.
                </p>
              ) : (
                <div style={{ maxHeight: 420, overflowY: 'auto' }}>
                  {snapshot.notifications.map((n) => (
                    <div key={n.id} className={`notif-item ${n.urgent ? 'urgent' : ''}`}>
                      <div className="row" style={{ justifyContent: 'space-between' }}>
                        <strong>
                          {n.appName} • {n.sender || n.title}
                        </strong>
                        <span className={`badge ${n.urgent ? 'urgent' : ''}`}>
                          {n.urgent
                            ? `Urgent${n.urgentReason ? ` · ${n.urgentReason}` : ''}`
                            : n.category}
                        </span>
                      </div>
                      <div style={{ marginTop: 6, fontSize: 13.5 }}>{n.text || n.title}</div>
                      <div className="muted" style={{ marginTop: 4, fontSize: 11.5 }}>
                        {new Date(n.timestamp).toLocaleTimeString()}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          </div>
        )}

        {tab === 'pair' && (
          <div className="grid-2">
            <section className="card">
              <h3 className="card-title">Encrypted P2P Pairing</h3>
              <p className="muted" style={{ marginBottom: 14 }}>
                Select the LAN IP shared with your phone (Wi-Fi or hotspot), then generate a
                one-time QR code and 6-digit PIN.
              </p>

              <div className="row" style={{ marginBottom: 16 }}>
                <select
                  className="select"
                  style={{ flex: 1 }}
                  value={snapshot.settings.selectedIp ?? ''}
                  onChange={(e) =>
                    void window.studyBuddy.updateSettings({
                      selectedIp: e.target.value || null
                    })
                  }
                >
                  <option value="">Auto-select preferred LAN adapter</option>
                  {snapshot.adapters.map((a) => (
                    <option key={`${a.name}-${a.address}`} value={a.address}>
                      {a.address} — {a.name}
                      {a.isLikelyHotspot ? ' (Hotspot)' : ''}
                      {a.isLikelyVirtual ? ' (Virtual)' : ''}
                    </option>
                  ))}
                </select>
                <button className="btn" onClick={() => void window.studyBuddy.refreshAdapters()}>
                  <RefreshCw size={14} />
                </button>
              </div>

              {!snapshot.pairing.active ? (
                <button
                  className="btn primary"
                  onClick={() => void window.studyBuddy.startPairing()}
                >
                  <QrCode size={15} /> Generate QR & 6-Digit Code
                </button>
              ) : (
                <div className="row" style={{ alignItems: 'flex-start', gap: 22 }}>
                  {snapshot.pairing.qrDataUrl && (
                    <div className="qr-frame">
                      <img
                        src={snapshot.pairing.qrDataUrl}
                        alt="StudyBuddy Pairing QR"
                        style={{ width: 220, height: 220, display: 'block' }}
                      />
                    </div>
                  )}
                  <div>
                    <div className="muted">Manual IP & Port</div>
                    <div style={{ fontWeight: 700, fontSize: 16, marginBottom: 12, fontVariantNumeric: 'tabular-nums' }}>
                      {snapshot.pairing.qrPayload?.pcIp}:{snapshot.pairing.qrPayload?.port}
                    </div>
                    <div className="muted">6-Digit Pairing PIN</div>
                    <div className="pin-6">{snapshot.pairing.manualCode6}</div>
                    <div className="muted" style={{ marginTop: 8 }}>
                      Attempts remaining: {snapshot.pairing.attemptsRemaining}
                    </div>
                    <button
                      className="btn danger"
                      style={{ marginTop: 14 }}
                      onClick={() => void window.studyBuddy.cancelPairing()}
                    >
                      Cancel Pairing
                    </button>
                  </div>
                </div>
              )}
            </section>

            <section className="card">
              <h3 className="card-title">Paired Devices ({snapshot.pairedDevices.length})</h3>
              {snapshot.pairedDevices.length === 0 ? (
                <p className="muted">No phones paired yet. Unpaired devices are rejected.</p>
              ) : (
                snapshot.pairedDevices.map((d) => (
                  <div key={d.deviceId} className="notif-item">
                    <div className="row" style={{ justifyContent: 'space-between' }}>
                      <div className="row">
                        <Smartphone size={16} />
                        <strong>{d.deviceName}</strong>
                      </div>
                      <button
                        className="btn danger"
                        onClick={() => void window.studyBuddy.unpairDevice(d.deviceId)}
                      >
                        Unpair
                      </button>
                    </div>
                    <div className="muted" style={{ marginTop: 6, fontSize: 12 }}>
                      ID: <code>{d.deviceId}</code>
                    </div>
                    <div className="muted" style={{ fontSize: 12 }}>
                      Last seen: {new Date(d.lastSeenAt).toLocaleString()}
                    </div>
                  </div>
                ))
              )}
            </section>
          </div>
        )}

        {tab === 'phone' && <PhoneControlPanel snapshot={snapshot} />}

        {tab === 'blocker' && (
          <div className="grid-2">
            <ProfileEditorCard
              profile={activeProfile}
              allProfiles={snapshot.profiles}
              onSelect={setSelectedProfileId}
            />
            <ScheduleEditorCard schedules={snapshot.schedules} profiles={snapshot.profiles} />
          </div>
        )}

        {tab === 'troubleshooting' && (
          <div className="grid-2">
            <section className="card">
              <h3 className="card-title">1. Windows Firewall Rule</h3>
              <p className="muted" style={{ marginBottom: 12 }}>
                If your Wi-Fi network is set to Public, Windows Defender Firewall blocks incoming
                phone connections on TCP port {snapshot.settings.port}. Run this in an{' '}
                <strong>Administrator PowerShell</strong>:
              </p>
              <div className="code-box">{snapshot.firewallRuleCommand}</div>
              <div className="row" style={{ marginTop: 12 }}>
                <button
                  className="btn primary"
                  onClick={() =>
                    void copyWithFeedback(snapshot.firewallRuleCommand, 'Copied to clipboard')
                  }
                >
                  <Copy size={14} /> Copy Command
                </button>
                {copiedMsg && <span className="muted">{copiedMsg}</span>}
              </div>
            </section>

            <section className="card">
              <h3 className="card-title">2. Router Isolation & Hotspot Fallback</h3>
              <ul className="muted" style={{ lineHeight: 1.65, paddingLeft: 18 }}>
                <li>
                  <strong>Router Client Isolation:</strong> Guest, hotel, and campus networks often
                  block device-to-device traffic. Switch to your private Wi-Fi or disable AP
                  Isolation.
                </li>
                <li>
                  <strong>Phone Hotspot Fallback:</strong> Enable Mobile Hotspot on Android (mobile
                  data can stay OFF), connect your PC to the hotspot, pick the hotspot IP in{' '}
                  <em>Pair Your Phone</em>, and reconnect.
                </li>
                <li>
                  <strong>VPN / WSL Adapters:</strong> Pick your <code>192.168.x.x</code> Wi-Fi IP
                  explicitly if virtual adapters are listed.
                </li>
              </ul>
              <div className="row" style={{ marginTop: 10 }}>
                <Wifi size={16} color="#0a84ff" />
                <span className="muted">
                  LAN IPs:{' '}
                  {snapshot.adapters.map((a) => `${a.address} (${a.name})`).join(', ') || 'None'}
                </span>
              </div>
            </section>
          </div>
        )}
      </main>
    </div>
  );
}

function ProfileEditorCard({
  profile,
  allProfiles,
  onSelect
}: {
  profile: StudyProfile;
  allProfiles: StudyProfile[];
  onSelect: (id: StudyProfileId) => void;
}) {
  const [domainsText, setDomainsText] = useState(profile.blockedDomains.join(', '));
  const [procsText, setProcsText] = useState(profile.blockedProcesses.join(', '));
  const [blockWebsites, setBlockWebsites] = useState(profile.blockWebsites);
  const [blockApps, setBlockApps] = useState(profile.blockApps);
  const [autoClose, setAutoClose] = useState(profile.autoCloseBlockedApps);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    setDomainsText(profile.blockedDomains.join(', '));
    setProcsText(profile.blockedProcesses.join(', '));
    setBlockWebsites(profile.blockWebsites);
    setBlockApps(profile.blockApps);
    setAutoClose(profile.autoCloseBlockedApps);
  }, [profile]);

  const handleSave = async () => {
    await window.studyBuddy.saveProfile({
      ...profile,
      blockedDomains: domainsText
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean),
      blockedProcesses: procsText
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean),
      blockWebsites,
      blockApps,
      autoCloseBlockedApps: autoClose
    });
    setSaved(true);
    setTimeout(() => setSaved(false), 1800);
  };

  return (
    <section className="card">
      <h3 className="card-title">Focus Profile Rules</h3>
      <select
        className="select"
        style={{ marginBottom: 12, marginTop: 6 }}
        value={profile.id}
        onChange={(e) => onSelect(e.target.value as StudyProfileId)}
      >
        {allProfiles.map((p) => (
          <option key={p.id} value={p.id}>
            {p.name}
          </option>
        ))}
      </select>

      <label className="muted">Blocked Websites (hosts file during Focus)</label>
      <textarea
        className="textarea"
        rows={3}
        style={{ marginTop: 5, marginBottom: 12 }}
        value={domainsText}
        onChange={(e) => setDomainsText(e.target.value)}
      />

      <label className="muted">Blocked Desktop Apps (comma-separated)</label>
      <textarea
        className="textarea"
        rows={2}
        style={{ marginTop: 5, marginBottom: 12 }}
        value={procsText}
        onChange={(e) => setProcsText(e.target.value)}
      />

      <div style={{ marginBottom: 14 }}>
        <label className="toggle-row">
          <span>Block distracting websites</span>
          <input
            type="checkbox"
            checked={blockWebsites}
            onChange={(e) => setBlockWebsites(e.target.checked)}
          />
        </label>
        <label className="toggle-row">
          <span>Monitor distracting apps</span>
          <input
            type="checkbox"
            checked={blockApps}
            onChange={(e) => setBlockApps(e.target.checked)}
          />
        </label>
        <label className="toggle-row">
          <span>Auto-close blocked apps</span>
          <input
            type="checkbox"
            checked={autoClose}
            onChange={(e) => setAutoClose(e.target.checked)}
          />
        </label>
      </div>

      <div className="row">
        <button className="btn primary" onClick={() => void handleSave()}>
          Save Profile
        </button>
        {saved && <span className="muted">Saved</span>}
      </div>
    </section>
  );
}

function ScheduleEditorCard({
  schedules,
  profiles
}: {
  schedules: StudySchedule[];
  profiles: StudyProfile[];
}) {
  const sched = schedules[0];
  if (!sched) return null;

  const updateFirst = (patch: Partial<StudySchedule>) => {
    const next = [{ ...sched, ...patch }, ...schedules.slice(1)];
    void window.studyBuddy.saveSchedules(next);
  };

  const toggleDay = (day: number) => {
    const exists = sched.daysOfWeek.includes(day);
    const days = exists
      ? sched.daysOfWeek.filter((d) => d !== day)
      : [...sched.daysOfWeek, day].sort();
    updateFirst({ daysOfWeek: days });
  };

  return (
    <section className="card">
      <h3 className="card-title">Recurring Schedule</h3>
      <p className="muted" style={{ marginBottom: 12 }}>
        Automatically starts and ends Focus Mode on chosen days.
      </p>

      <label className="toggle-row" style={{ marginBottom: 12 }}>
        <strong>{sched.label}</strong>
        <input
          type="checkbox"
          checked={sched.enabled}
          onChange={(e) => updateFirst({ enabled: e.target.checked })}
        />
      </label>

      <div className="row" style={{ marginBottom: 14 }}>
        {DAY_LABELS.map((lbl, idx) => (
          <button
            key={lbl}
            className={`btn ${sched.daysOfWeek.includes(idx) ? 'primary' : ''}`}
            onClick={() => toggleDay(idx)}
          >
            {lbl}
          </button>
        ))}
      </div>

      <div className="row">
        <div>
          <div className="muted">Start</div>
          <input
            className="input"
            type="time"
            value={sched.startTime}
            onChange={(e) => updateFirst({ startTime: e.target.value })}
          />
        </div>
        <div>
          <div className="muted">End</div>
          <input
            className="input"
            type="time"
            value={sched.endTime}
            onChange={(e) => updateFirst({ endTime: e.target.value })}
          />
        </div>
        <div style={{ flex: 1 }}>
          <div className="muted">Profile</div>
          <select
            className="select"
            value={sched.profileId}
            onChange={(e) => updateFirst({ profileId: e.target.value as StudyProfileId })}
          >
            {profiles.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        </div>
      </div>
    </section>
  );
}

function PhoneControlPanel({ snapshot }: { snapshot: DashboardSnapshot }) {
  const [search, setSearch] = useState('');
  const [customMins, setCustomMins] = useState<number>(10);
  const phoneControl = snapshot.phoneControl;

  if (snapshot.connectionStatus !== 'connected' || !phoneControl) {
    return (
      <section className="card">
        <h3 className="card-title">Connect Your Android Phone</h3>
        <p className="muted">
          Once your phone is connected, its apps and Reels/Shorts/Spotlight controls appear here so
          you can lock distracting apps or grant timed access (e.g., 10 min) right from your PC.
        </p>
      </section>
    );
  }

  const sv = phoneControl.shortVideo;
  const updateSv = (patch: Partial<typeof sv>) => {
    void window.studyBuddy.setPhoneShortVideoRules({ ...sv, ...patch });
  };

  const now = Date.now();
  const filteredApps = phoneControl.apps.filter(
    (a) =>
      !search.trim() ||
      a.appName.toLowerCase().includes(search.toLowerCase()) ||
      a.packageName.toLowerCase().includes(search.toLowerCase())
  );

  return (
    <div className="grid-2">
      <section className="card">
        <h3 className="card-title">Short-Video Blocker on Phone</h3>
        <p className="muted" style={{ marginBottom: 12 }}>
          Control Instagram Reels, YouTube Shorts & Snapchat Spotlight on your phone from here.
        </p>
        <label className="toggle-row">
          <span>Block Instagram Reels (keeps DMs)</span>
          <input
            type="checkbox"
            checked={sv.blockInstagramReels}
            onChange={(e) => updateSv({ blockInstagramReels: e.target.checked })}
          />
        </label>
        <label className="toggle-row">
          <span>Block YouTube Shorts (keeps lectures)</span>
          <input
            type="checkbox"
            checked={sv.blockYoutubeShorts}
            onChange={(e) => updateSv({ blockYoutubeShorts: e.target.checked })}
          />
        </label>
        <label className="toggle-row">
          <span>Block Snapchat Spotlight</span>
          <input
            type="checkbox"
            checked={sv.blockSnapchatSpotlight}
            onChange={(e) => updateSv({ blockSnapchatSpotlight: e.target.checked })}
          />
        </label>
        <label className="toggle-row">
          <span>Always On 24/7 (even outside Focus Mode)</span>
          <input
            type="checkbox"
            checked={sv.shortFormAlwaysOn}
            onChange={(e) => updateSv({ shortFormAlwaysOn: e.target.checked })}
          />
        </label>
      </section>

      <section className="card">
        <div className="row" style={{ justifyContent: 'space-between', marginBottom: 10 }}>
          <h3 className="card-title" style={{ margin: 0 }}>
            Timed Phone App Access
          </h3>
          <div className="row">
            <span className="muted">Custom:</span>
            <input
              className="input"
              type="number"
              min={1}
              max={240}
              style={{ width: 72, textAlign: 'center' }}
              value={customMins}
              onChange={(e) => setCustomMins(Math.max(1, Number(e.target.value) || 10))}
            />
            <span className="muted">min</span>
          </div>
        </div>
        <p className="muted" style={{ marginBottom: 10 }}>
          Grant temporary access to any phone app for X minutes — it automatically locks again when
          time expires.
        </p>
        <input
          className="input"
          placeholder="Search phone apps (e.g. Instagram, YouTube)..."
          style={{ marginBottom: 12 }}
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
        <div style={{ maxHeight: 420, overflowY: 'auto' }}>
          {filteredApps.map((app) => {
            const unlockRemMins =
              app.tempUnlockUntil && app.tempUnlockUntil > now
                ? Math.max(1, Math.ceil((app.tempUnlockUntil - now) / 60_000))
                : 0;
            return (
              <div key={app.packageName} className="notif-item">
                <div className="row" style={{ justifyContent: 'space-between' }}>
                  <div>
                    <strong>{app.appName}</strong>
                    <div className="muted" style={{ fontSize: 11.5 }}>
                      {app.packageName}
                    </div>
                  </div>
                  <div className="row">
                    {unlockRemMins > 0 ? (
                      <>
                        <span className="badge" style={{ background: 'rgba(48,209,88,0.2)', color: '#30d158' }}>
                          Open · {unlockRemMins}m left
                        </span>
                        <button
                          className="btn danger"
                          onClick={() => void window.studyBuddy.tempUnlockPhoneApp(app.packageName, 0)}
                        >
                          Lock Now
                        </button>
                      </>
                    ) : app.blocked ? (
                      <>
                        <span className="badge urgent">Locked</span>
                        <button
                          className="btn primary"
                          onClick={() =>
                            void window.studyBuddy.tempUnlockPhoneApp(app.packageName, customMins)
                          }
                        >
                          Allow {customMins}m
                        </button>
                        <button
                          className="btn"
                          onClick={() =>
                            void window.studyBuddy.setPhoneAppBlocked(
                              app.packageName,
                              app.appName,
                              false
                            )
                          }
                        >
                          Unblock
                        </button>
                      </>
                    ) : (
                      <>
                        <button
                          className="btn"
                          onClick={() =>
                            void window.studyBuddy.tempUnlockPhoneApp(app.packageName, customMins)
                          }
                        >
                          Allow {customMins}m then Lock
                        </button>
                        <button
                          className="btn danger"
                          onClick={() =>
                            void window.studyBuddy.setPhoneAppBlocked(
                              app.packageName,
                              app.appName,
                              true
                            )
                          }
                        >
                          Lock
                        </button>
                      </>
                    )}
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      </section>
    </div>
  );
}
