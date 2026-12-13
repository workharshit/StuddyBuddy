import EventEmitter from 'node:events';
import {
  StudyProfile,
  StudyProfileId,
  StudySchedule,
  StudyState
} from '../shared/types';
import { PcDistractionBlocker } from './blocker';
import { LocalDataStore } from './store';

export function isScheduleActiveAt(schedule: StudySchedule, date: Date): boolean {
  if (!schedule.enabled) return false;
  if (!schedule.daysOfWeek.includes(date.getDay())) return false;

  const [sh, sm] = schedule.startTime.split(':').map(Number);
  const [eh, em] = schedule.endTime.split(':').map(Number);
  if ([sh, sm, eh, em].some((n) => Number.isNaN(n))) return false;

  const nowMins = date.getHours() * 60 + date.getMinutes();
  const startMins = sh * 60 + sm;
  const endMins = eh * 60 + em;
  if (endMins <= startMins) {
    return nowMins >= startMins || nowMins < endMins;
  }
  return nowMins >= startMins && nowMins < endMins;
}

export class StudyManager extends EventEmitter<{
  stateChanged: [StudyState];
  distractionDetected: [processName: string, closed: boolean];
}> {
  private state: StudyState;
  private tickTimer: NodeJS.Timeout | null = null;
  private activeScheduleId: string | null = null;

  constructor(
    private readonly dataStore: LocalDataStore,
    private readonly blocker: PcDistractionBlocker
  ) {
    super();
    const defaultProfile = dataStore.getState().profiles[0];
    this.state = {
      active: false,
      profileId: defaultProfile?.id ?? 'normal',
      profileName: defaultProfile?.name ?? 'Normal Study',
      startedAt: null,
      endsAt: null,
      remainingMinutes: 0,
      blockedCountPhone: 0,
      blockedCountPc: 0,
      updatedAt: Date.now()
    };
  }

  startLoop(): void {
    if (this.tickTimer) clearInterval(this.tickTimer);
    this.tickTimer = setInterval(() => this.tick(), 10_000);
  }

  stopLoop(): void {
    if (this.tickTimer) {
      clearInterval(this.tickTimer);
      this.tickTimer = null;
    }
    this.blocker.stopProcessMonitor();
    this.blocker.disableWebsiteBlock();
  }

  getState(): StudyState {
    return { ...this.state };
  }

  startSession(profileId: StudyProfileId, durationMinutes?: number): StudyState {
    const profile = this.findProfile(profileId);
    const mins = durationMinutes ?? profile.defaultDurationMinutes;
    const now = Date.now();
    const endsAt = now + mins * 60_000;

    this.state = {
      active: true,
      profileId: profile.id,
      profileName: profile.name,
      startedAt: now,
      endsAt,
      remainingMinutes: mins,
      blockedCountPhone: this.state.blockedCountPhone,
      blockedCountPc: 0,
      updatedAt: now
    };

    if (profile.blockWebsites) {
      this.blocker.enableWebsiteBlock(profile.blockedDomains);
    }
    if (profile.blockApps) {
      this.blocker.startProcessMonitor(
        profile.blockedProcesses,
        profile.autoCloseBlockedApps,
        (proc, closed) => {
          this.state.blockedCountPc += 1;
          this.state.updatedAt = Date.now();
          this.emit('distractionDetected', proc, closed);
          this.emit('stateChanged', this.getState());
        }
      );
    }

    this.emit('stateChanged', this.getState());
    return this.getState();
  }

  stopSession(): StudyState {
    this.activeScheduleId = null;
    this.blocker.stopProcessMonitor();
    this.blocker.disableWebsiteBlock();

    this.state = {
      ...this.state,
      active: false,
      startedAt: null,
      endsAt: null,
      remainingMinutes: 0,
      updatedAt: Date.now()
    };
    this.emit('stateChanged', this.getState());
    return this.getState();
  }

  applyRemoteStudyState(remote: StudyState): void {
    if (remote.updatedAt <= this.state.updatedAt) return;
    if (remote.active && !this.state.active) {
      const mins = Math.max(1, remote.remainingMinutes || 50);
      this.startSession(remote.profileId, mins);
      this.state.blockedCountPhone = remote.blockedCountPhone;
      this.state.updatedAt = remote.updatedAt;
      this.emit('stateChanged', this.getState());
    } else if (!remote.active && this.state.active) {
      this.stopSession();
    } else {
      this.state.blockedCountPhone = remote.blockedCountPhone;
      this.state.updatedAt = remote.updatedAt;
      this.emit('stateChanged', this.getState());
    }
  }

  private tick(): void {
    const now = new Date();
    const nowMs = now.getTime();

    if (this.state.active && this.state.endsAt) {
      if (nowMs >= this.state.endsAt) {
        this.stopSession();
        return;
      }
      const nextRem = Math.max(1, Math.ceil((this.state.endsAt - nowMs) / 60_000));
      if (nextRem !== this.state.remainingMinutes) {
        this.state.remainingMinutes = nextRem;
        this.state.updatedAt = nowMs;
        this.emit('stateChanged', this.getState());
      }
    }

    // Evaluate automatic schedules
    const schedules = this.dataStore.getState().schedules;
    const matched = schedules.find((s) => isScheduleActiveAt(s, now));
    if (matched && !this.state.active) {
      this.activeScheduleId = matched.id;
      const [eh, em] = matched.endTime.split(':').map(Number);
      const endTarget = new Date(now);
      endTarget.setHours(eh, em, 0, 0);
      if (endTarget.getTime() <= nowMs) {
        endTarget.setDate(endTarget.getDate() + 1);
      }
      const mins = Math.max(1, Math.ceil((endTarget.getTime() - nowMs) / 60_000));
      this.startSession(matched.profileId, mins);
    } else if (!matched && this.activeScheduleId && this.state.active) {
      this.stopSession();
    }
  }

  private findProfile(id: StudyProfileId): StudyProfile {
    const profiles = this.dataStore.getState().profiles;
    return profiles.find((p) => p.id === id) ?? profiles[0];
  }
}
