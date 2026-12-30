import { AiSummaryPanel } from './ai-summary.panel';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, map, of, startWith, switchMap, tap } from 'rxjs';

interface Count { value: string | null; label: string; count: number; }
interface WeeklyReport {
  cafeName: string; role: string; weekStart: string; weekEnd: string;
  timeZone: string; totalComments: number; categories: Count[]; sources: Count[];
}

@Component({
  selector: 'app-weekly-report-page',
  imports: [FormsModule, RouterLink, AiSummaryPanel],
  templateUrl: './weekly-report.page.html',
})
export class WeeklyReportPage {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  private readonly dates = new Subject<string>();
  readonly report = signal<WeeklyReport | null>(null);
  readonly loading = signal(false);
  readonly error = signal('');
  selectedDate = this.todayInAmman();

  constructor() {
    this.dates.pipe(
      startWith(this.selectedDate),
      tap(() => { this.loading.set(true); this.error.set(''); this.report.set(null); }),
      // A later selection cancels the earlier request, so old counts cannot replace the selected week.
      switchMap(date => this.http.get<WeeklyReport>('/api/reports/weekly', {params: {date}}).pipe(
        map(report => ({report, error: ''})),
        catchError((response: HttpErrorResponse) => of({
          report: null,
          error: response.error?.message || 'Could not load the weekly report. Please try again.',
        })),
      )),
      takeUntilDestroyed(this.destroyRef),
    ).subscribe(result => {
      this.loading.set(false); this.report.set(result.report); this.error.set(result.error);
    });
  }

  load(): void {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(this.selectedDate)) {
      this.report.set(null); this.error.set('Choose a date to select its week.'); return;
    }
    this.dates.next(this.selectedDate);
  }

  private todayInAmman(): string {
    const parts = new Intl.DateTimeFormat('en-GB', {
      timeZone: 'Asia/Amman', year: 'numeric', month: '2-digit', day: '2-digit',
    }).formatToParts(new Date());
    const part = (name: string) => parts.find(p => p.type === name)!.value;
    return part('year') + '-' + part('month') + '-' + part('day');
  }

  displayDate(value: string): string {
    // Format a date-only label without the browser's local timezone changing the day.
    return new Intl.DateTimeFormat('en-GB', {dateStyle: 'medium', timeZone: 'UTC'})
      .format(new Date(value + 'T00:00:00Z'));
  }
}
