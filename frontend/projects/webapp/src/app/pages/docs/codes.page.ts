import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { LineCodes } from '../../api/models/line-codes';
import { ValidatorCode } from '../../api/models/validator-code';
import { GuidanceService } from '../../api/services/guidance.service';
import { quietRequest } from '../../core/http-error.interceptor';
import { scrollToFragmentOnceRendered } from './scroll-to-fragment';

/** A piece of one of jmzTab-m's texts: plain text, or the n-th value a message names (from 1). */
export type TemplatePart = { readonly text: string } | { readonly placeholder: number };

/** Splits one of jmzTab-m's texts at its placeholders {0}, {1}, ...; the parts number them from 1. */
export function templateParts(text: string): TemplatePart[] {
  const parts: TemplatePart[] = [];
  let last = 0;
  for (const m of text.matchAll(/\{(\d+)\}/g)) {
    if (m.index > last) parts.push({ text: text.slice(last, m.index) });
    parts.push({ placeholder: Number(m[1]) + 1 });
    last = m.index + m[0].length;
  }
  if (last < text.length) parts.push({ text: text.slice(last) });
  return parts;
}

/** How the other line differs for a code: another meaning, another level, or no such code. */
export interface OtherLine {
  readonly line: string;
  readonly kind: 'meaning' | 'level' | 'missing';
  /** The other line's code with the same number, unless it has none. */
  readonly code?: ValidatorCode;
}

/** A code as the page shows it. */
interface ShownCode {
  readonly code: ValidatorCode;
  readonly message: TemplatePart[];
  readonly fix: TemplatePart[];
  readonly other: OtherLine | null;
}

const LEVELS: readonly { readonly level: string; readonly title: string; readonly css: string }[] =
  [
    { level: 'Error', title: 'Errors', css: 'lifs-lvl--error' },
    { level: 'Warn', title: 'Warnings', css: 'lifs-lvl--warn' },
    { level: 'Info', title: 'Information', css: 'lifs-lvl--info' },
  ];

/**
 * Every code the validator of an mzTab-M line reports, with jmzTab-m's message, cause and fix, the common
 * problems that explain it, and where the other line differs. The line is the address's `line` query
 * parameter, the first line by default; `#Error-2073` scrolls to a code.
 */
@Component({
  selector: 'app-codes-page',
  imports: [MatButtonToggleModule, MatProgressSpinnerModule, RouterLink],
  templateUrl: './codes.page.html',
  styleUrl: './codes.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CodesPage {
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  private readonly loaded = toSignal(
    inject(GuidanceService)
      .listErrorCodes(undefined, quietRequest())
      .pipe(catchError(() => of(null))),
    { initialValue: undefined },
  );
  private readonly requestedLine = toSignal(
    this.route.queryParamMap.pipe(map((p) => p.get('line'))),
    {
      initialValue: this.route.snapshot.queryParamMap.get('line'),
    },
  );

  protected readonly loading = computed(() => this.loaded() === undefined);
  protected readonly failed = computed(() => this.loaded() === null);
  protected readonly lines = computed<LineCodes[]>(() => this.loaded() ?? []);
  /** The shown line: the requested one if it has codes, else the first. */
  protected readonly current = computed<LineCodes | null>(() => {
    const lines = this.lines();
    return lines.find((l) => l.line === this.requestedLine()) ?? lines[0] ?? null;
  });
  protected readonly search = signal('');

  /** The shown codes by level, errors first; a level without codes is left out. */
  protected readonly groups = computed(() => {
    const current = this.current();
    if (!current) return [];
    const others = this.lines().filter((l) => l.line !== current.line);
    const term = this.search().trim().toLowerCase();
    const shown = (current.codes ?? [])
      .filter((c) => !term || searchable(c).includes(term))
      .map((c) => this.shown(c, others));
    return LEVELS.map((l) => ({
      ...l,
      codes: shown.filter((s) => s.code.level === l.level),
    })).filter((g) => g.codes.length > 0);
  });
  protected readonly empty = computed(() => !!this.current() && this.groups().length === 0);

  constructor() {
    // A link to a code (/docs/codes?line=2.0#Error-2073): scroll again once the codes are in the page.
    scrollToFragmentOnceRendered(() => !!this.loaded());
  }

  protected selectLine(line: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { line },
      replaceUrl: true,
    });
  }

  protected onSearch(event: Event): void {
    this.search.set((event.target as HTMLInputElement).value);
  }

  protected isPlaceholder(part: TemplatePart): part is { placeholder: number } {
    return 'placeholder' in part;
  }

  protected textOf(part: TemplatePart): string {
    return 'text' in part ? part.text : '';
  }

  private shown(code: ValidatorCode, others: LineCodes[]): ShownCode {
    return {
      code,
      message: templateParts(code.message ?? ''),
      fix: templateParts(code.fix ?? ''),
      other: otherLine(code, others),
    };
  }
}

function searchable(c: ValidatorCode): string {
  return [c.typeCode, String(c.code), c.keyword, c.category, c.message, c.cause, c.fix]
    .join('\n')
    .toLowerCase();
}

/** The first other line on which the code with this number differs, if any. */
function otherLine(code: ValidatorCode, others: LineCodes[]): OtherLine | null {
  for (const other of others) {
    const same = (other.codes ?? []).find((c) => c.code === code.code);
    const line = other.line ?? '';
    if (!same) return { line, kind: 'missing' };
    if (same.keyword !== code.keyword) return { line, kind: 'meaning', code: same };
    if (same.level !== code.level) return { line, kind: 'level', code: same };
  }
  return null;
}
