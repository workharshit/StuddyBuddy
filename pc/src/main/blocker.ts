import fs from 'node:fs';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { BlockerStatus } from '../shared/types';

const execFileAsync = promisify(execFile);

const HOSTS_START_MARKER = '# >>> StudyBuddy Focus Block START';
const HOSTS_END_MARKER = '# <<< StudyBuddy Focus Block END';

export function getOsHostsPath(): string {
  if (process.platform === 'win32') {
    const sysRoot = process.env.SystemRoot || 'C:\\Windows';
    return `${sysRoot}\\System32\\drivers\\etc\\hosts`;
  }
  return '/etc/hosts';
}

export function normalizeDomainsForHosts(domains: string[]): string[] {
  const unique = new Set<string>();
  for (const raw of domains) {
    const cleaned = raw
      .trim()
      .toLowerCase()
      .replace(/^https?:\/\//, '')
      .replace(/\/.*$/, '')
      .replace(/:\d+$/, '');
    if (!cleaned || !/^[a-z0-9.-]+$/.test(cleaned)) continue;
    unique.add(cleaned);
    if (!cleaned.startsWith('www.') && cleaned.split('.').length === 2) {
      unique.add(`www.${cleaned}`);
    }
  }
  return Array.from(unique).sort();
}

export function applyHostsBlockSection(existingContent: string, domains: string[]): string {
  const stripped = stripHostsBlockSection(existingContent).trimEnd();
  const normalized = normalizeDomainsForHosts(domains);
  if (normalized.length === 0) {
    return stripped + '\n';
  }
  const lines = [
    HOSTS_START_MARKER,
    ...normalized.flatMap((d) => [`127.0.0.1 ${d}`, `::1 ${d}`]),
    HOSTS_END_MARKER
  ];
  return `${stripped}\n\n${lines.join('\n')}\n`;
}

export function stripHostsBlockSection(existingContent: string): string {
  const startIdx = existingContent.indexOf(HOSTS_START_MARKER);
  const endIdx = existingContent.indexOf(HOSTS_END_MARKER);
  if (startIdx === -1 || endIdx === -1 || endIdx < startIdx) {
    return existingContent;
  }
  const before = existingContent.slice(0, startIdx).replace(/\r?\n+$/, '');
  const after = existingContent.slice(endIdx + HOSTS_END_MARKER.length).replace(/^\r?\n+/, '');
  return after ? `${before}\n${after}` : `${before}\n`;
}

export function matchBlockedProcesses(
  runningProcesses: string[],
  blockedPatterns: string[]
): string[] {
  const normalizedBlocked = blockedPatterns
    .map((p) => p.trim().toLowerCase())
    .filter(Boolean);
  if (normalizedBlocked.length === 0) return [];

  const matched = new Set<string>();
  for (const proc of runningProcesses) {
    const lower = proc.toLowerCase();
    for (const pattern of normalizedBlocked) {
      const barePattern = pattern.replace(/\.exe$/i, '');
      const bareProc = lower.replace(/\.exe$/i, '');
      if (lower === pattern || bareProc === barePattern) {
        matched.add(proc);
      }
    }
  }
  return Array.from(matched);
}

export class PcDistractionBlocker {
  private status: BlockerStatus = {
    hostsBlockActive: false,
    hostsError: null,
    lastBlockedProcess: null,
    blockedEventsCount: 0
  };
  private processTimer: NodeJS.Timeout | null = null;
  private recentlyReported = new Map<string, number>();

  constructor(private readonly hostsPath: string = getOsHostsPath()) {}

  getStatus(): BlockerStatus {
    return { ...this.status };
  }

  enableWebsiteBlock(domains: string[]): BlockerStatus {
    try {
      const current = fs.existsSync(this.hostsPath) ? fs.readFileSync(this.hostsPath, 'utf8') : '';
      const updated = applyHostsBlockSection(current, domains);
      fs.writeFileSync(this.hostsPath, updated, 'utf8');
      this.status.hostsBlockActive = normalizeDomainsForHosts(domains).length > 0;
      this.status.hostsError = null;
    } catch (err) {
      this.status.hostsBlockActive = false;
      this.status.hostsError =
        err instanceof Error
          ? `Hosts file update requires administrator/root permissions (${err.message}).`
          : 'Hosts file update requires administrator permissions.';
    }
    return this.getStatus();
  }

  disableWebsiteBlock(): BlockerStatus {
    try {
      if (fs.existsSync(this.hostsPath)) {
        const current = fs.readFileSync(this.hostsPath, 'utf8');
        const cleaned = stripHostsBlockSection(current);
        if (cleaned !== current) {
          fs.writeFileSync(this.hostsPath, cleaned, 'utf8');
        }
      }
      this.status.hostsBlockActive = false;
      this.status.hostsError = null;
    } catch (err) {
      this.status.hostsError =
        err instanceof Error ? err.message : 'Unable to clean hosts file block.';
    }
    return this.getStatus();
  }

  startProcessMonitor(
    blockedProcesses: string[],
    autoClose: boolean,
    onBlockedDetected: (processName: string, closed: boolean) => void
  ): void {
    this.stopProcessMonitor();
    if (blockedProcesses.length === 0) return;

    const scan = async () => {
      try {
        const running = await listRunningProcessNames();
        const hits = matchBlockedProcesses(running, blockedProcesses);
        const now = Date.now();
        for (const hit of hits) {
          const last = this.recentlyReported.get(hit) ?? 0;
          if (now - last < 15_000) continue;
          this.recentlyReported.set(hit, now);

          let closed = false;
          if (autoClose) {
            closed = await terminateProcessByName(hit);
          }
          this.status.lastBlockedProcess = hit;
          this.status.blockedEventsCount += 1;
          onBlockedDetected(hit, closed);
        }
      } catch {
        // Ignore transient process enumeration errors
      }
    };

    void scan();
    this.processTimer = setInterval(() => void scan(), 5_000);
  }

  stopProcessMonitor(): void {
    if (this.processTimer) {
      clearInterval(this.processTimer);
      this.processTimer = null;
    }
    this.recentlyReported.clear();
  }
}

export async function listRunningProcessNames(): Promise<string[]> {
  if (process.platform === 'win32') {
    const { stdout } = await execFileAsync('tasklist', ['/FO', 'CSV', '/NH']);
    return stdout
      .split(/\r?\n/)
      .map((line) => line.trim())
      .filter(Boolean)
      .map((line) => {
        const match = /^"([^"]+)"/.exec(line);
        return match ? match[1] : '';
      })
      .filter(Boolean);
  }
  const { stdout } = await execFileAsync('ps', ['-A', '-o', 'comm=']);
  return stdout
    .split(/\r?\n/)
    .map((l) => l.trim().split('/').pop() || '')
    .filter(Boolean);
}

async function terminateProcessByName(processName: string): Promise<boolean> {
  try {
    if (process.platform === 'win32') {
      await execFileAsync('taskkill', ['/IM', processName, '/T', '/F']);
    } else {
      await execFileAsync('pkill', ['-f', processName]);
    }
    return true;
  } catch {
    return false;
  }
}
