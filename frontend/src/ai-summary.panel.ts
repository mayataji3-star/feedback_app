import { Component, DestroyRef, Input, OnChanges, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, map, of, switchMap } from 'rxjs';

interface Support { id: number; comment: string; createdAt: string; source: string; }
interface Theme { id: number; title: string; explanation: string; renamed: boolean; comments: Support[]; }
interface Saved { id: number; summary: string; generatedAt: string; model: string; stale: boolean; themes: Theme[]; }
interface SummaryView { weekStart: string; commentCount: number; enoughFeedback: boolean; saved: Saved | null; }

@Component({selector: 'app-ai-summary-panel', imports: [FormsModule], templateUrl: './ai-summary.panel.html'})
export class AiSummaryPanel implements OnChanges {
  @Input({required: true}) weekStart = '';
  @Input({required: true}) role = '';
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  private readonly weeks = new Subject<{week: string; version: number}>();
  private version = 0;
  readonly data = signal<SummaryView | null>(null);
  readonly loading = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  titles: Record<number, string> = {};
  constructor() {
    this.weeks.pipe(switchMap(selection => this.http.get<SummaryView>('/api/reports/weekly/summary', {params: {date: selection.week}}).pipe(
      map(data => ({...selection, data, error: ''})),
      catchError((response: HttpErrorResponse) => of({...selection, data: null, error: this.message(response)})),
    )), takeUntilDestroyed(this.destroyRef)).subscribe(result => {
      if (result.version !== this.version) return;
      this.loading.set(false); this.data.set(result.data); this.error.set(result.error);
      this.fillTitles();
    });
  }
  ngOnChanges(): void {
    this.version++; this.data.set(null); this.error.set(''); this.notice.set(''); this.busy.set(false); this.titles = {};
    this.refresh();
  }
  refresh(): void {
    if (!this.weekStart) return;
    this.loading.set(true); this.weeks.next({week: this.weekStart, version: this.version});
  }
  generate(): void {
    if (this.role !== 'OWNER' || this.busy() || !this.data()?.enoughFeedback) return;
    if (this.data()?.saved && !window.confirm('Regenerate the AI summary? This replaces its themes and any theme edits.')) return;
    const version = this.version;
    this.busy.set(true); this.error.set(''); this.notice.set('');
    this.http.post<SummaryView>('/api/reports/weekly/summary', {date: this.weekStart})
      .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: data => {
          if (version !== this.version) return;
          this.busy.set(false); this.data.set(data); this.fillTitles(); this.notice.set('AI-generated summary saved. Check the supporting comments before using it.');
        },
        error: (response: HttpErrorResponse) => {
          if (version !== this.version) return;
          this.busy.set(false); this.error.set(this.message(response));
        },
      });
  }
  rename(theme: Theme): void {
    const title = (this.titles[theme.id] || '').trim();
    if (!title || title.length > 80) { this.error.set('Enter a title between 1 and 80 characters.'); return; }
    this.edit(theme, title);
  }
  remove(theme: Theme): void {
    if (!window.confirm('Remove this theme? The original customer comments will be kept.')) return;
    this.edit(theme, null);
  }
  private edit(theme: Theme, title: string | null): void {
    if (this.role !== 'OWNER' || this.busy()) return;
    const version = this.version;
    this.busy.set(true); this.error.set(''); this.notice.set('');
    const path = '/api/reports/weekly/themes/' + theme.id;
    const request = title === null ? this.http.delete<void>(path) : this.http.patch<void>(path, {title});
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        if (version !== this.version) return;
        this.busy.set(false); this.notice.set(title === null ? 'Theme removed. Original feedback is unchanged.' : 'Theme title saved.'); this.refresh();
      },
      error: (response: HttpErrorResponse) => {
        if (version !== this.version) return;
        this.busy.set(false); this.error.set(this.message(response));
      },
    });
  }
  private fillTitles(): void {
    this.titles = Object.fromEntries((this.data()?.saved?.themes || []).map(theme => [theme.id, theme.title]));
  }
  private message(response: HttpErrorResponse): string {
    return response.error?.message || 'Could not load or change the AI summary. Please try again. Database counts remain available.';
  }
  generatedDate(value: string): string {
    return new Intl.DateTimeFormat('en-GB', {timeZone: 'Asia/Amman', dateStyle: 'medium', timeStyle: 'short'}).format(new Date(value));
  }
}
