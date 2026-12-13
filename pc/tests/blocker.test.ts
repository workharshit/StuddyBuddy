import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  applyHostsBlockSection,
  matchBlockedProcesses,
  normalizeDomainsForHosts,
  PcDistractionBlocker,
  stripHostsBlockSection
} from '../src/main/blocker';
import { isScheduleActiveAt } from '../src/main/studyManager';
import { StudySchedule } from '../src/shared/types';

describe('PC Distraction Blocker & Schedules', () => {
  it('normalizes domains and cleanly adds/removes StudyBuddy hosts section', () => {
    expect(normalizeDomainsForHosts(['https://YouTube.com/watch?v=1', 'reddit.com'])).toEqual([
      'reddit.com',
      'www.reddit.com',
      'www.youtube.com',
      'youtube.com'
    ]);

    const original = '127.0.0.1 localhost\n::1 localhost\n';
    const blocked = applyHostsBlockSection(original, ['youtube.com']);
    expect(blocked).toContain('127.0.0.1 youtube.com');
    expect(blocked).toContain('127.0.0.1 www.youtube.com');
    expect(blocked).toContain('127.0.0.1 localhost');

    const restored = stripHostsBlockSection(blocked);
    expect(restored.trim()).toBe(original.trim());
  });

  it('writes and restores a temporary hosts file via PcDistractionBlocker', () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sb-hosts-'));
    const fakeHosts = path.join(tmpDir, 'hosts');
    fs.writeFileSync(fakeHosts, '127.0.0.1 localhost\n', 'utf8');

    const blocker = new PcDistractionBlocker(fakeHosts);
    const onStatus = blocker.enableWebsiteBlock(['instagram.com']);
    expect(onStatus.hostsBlockActive).toBe(true);
    expect(fs.readFileSync(fakeHosts, 'utf8')).toContain('127.0.0.1 instagram.com');

    const offStatus = blocker.disableWebsiteBlock();
    expect(offStatus.hostsBlockActive).toBe(false);
    expect(fs.readFileSync(fakeHosts, 'utf8')).not.toContain('instagram.com');

    fs.rmSync(tmpDir, { recursive: true, force: true });
  });

  it('matches blocked desktop processes case-insensitively with or without .exe', () => {
    const running = ['explorer.exe', 'Discord.exe', 'code.exe', 'steam.exe'];
    expect(matchBlockedProcesses(running, ['discord', 'STEAM.EXE'])).toEqual([
      'Discord.exe',
      'steam.exe'
    ]);
  });

  it('evaluates weekday evening schedule accurately', () => {
    const schedule: StudySchedule = {
      id: 's1',
      label: 'Weekdays 6-9pm',
      profileId: 'normal',
      daysOfWeek: [1, 2, 3, 4, 5],
      startTime: '18:00',
      endTime: '21:00',
      enabled: true
    };
    // Monday 19:30 local
    expect(isScheduleActiveAt(schedule, new Date(2026, 11, 14, 19, 30, 0))).toBe(true);
    // Monday 17:59 local
    expect(isScheduleActiveAt(schedule, new Date(2026, 11, 14, 17, 59, 0))).toBe(false);
    // Sunday 19:30 local
    expect(isScheduleActiveAt(schedule, new Date(2026, 11, 13, 19, 30, 0))).toBe(false);
  });
});
