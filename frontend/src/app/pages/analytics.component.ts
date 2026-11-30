import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ApiService } from '../core/api.service';
import { OrderWindowRow } from '../core/models';

/**
 * The point of item 8, made visible: bars are 5 seconds wide, so placing a handful of orders and
 * watching them collapse into one bar is the demonstration.
 */
@Component({
  selector: 'app-analytics',
  standalone: true,
  imports: [CommonModule],
  template: `
    <div class="page-head">
      <h2>Live analytics</h2>
      <span class="hint">
        {{ windowSeconds() }}s tumbling window &middot; Kafka Streams &middot; refreshes every second
      </span>
    </div>

    <div class="grid cards">
      <div class="card"><div class="label">Current window orders</div>
        <div class="value">{{ current()?.orderCount ?? 0 }}</div></div>
      <div class="card"><div class="label">Current window value</div>
        <div class="value">{{ current()?.totalAmount ?? 0 }}</div></div>
      <div class="card"><div class="label">Closed windows held</div>
        <div class="value">{{ summary()['closedWindowsHeld'] ?? 0 }}</div></div>
      <div class="card"><div class="label">Orders in held windows</div>
        <div class="value">{{ summary()['ordersInClosedWindows'] ?? 0 }}</div></div>
    </div>

    <div class="card" style="margin-top:20px">
      <div class="label" style="margin-bottom:6px">Orders per window</div>
      <div class="bars">
        @for (w of bars(); track w.windowStart) {
          <div [style.height.%]="height(w)" [class.empty]="w.orderCount === 0"
               [title]="tip(w)"></div>
        } @empty {
          <div class="empty" style="width:100%"></div>
        }
      </div>
      <p class="hint">
        {{ bars().length ? 'oldest on the left, newest on the right' :
           'waiting for the first window to close' }}
      </p>
    </div>

    <h3 style="margin:24px 0 10px">Closed windows</h3>
    <table>
      <thead><tr><th>Window</th><th class="right">Orders</th><th class="right">Total</th></tr></thead>
      <tbody>
        @for (w of closed(); track w.windowStart) {
          <tr>
            <td class="mono">{{ w.windowStart | date:'HH:mm:ss' }} → {{ w.windowEnd | date:'HH:mm:ss' }}</td>
            <td class="right">{{ w.orderCount }}</td>
            <td class="right">{{ w.totalAmount }}</td>
          </tr>
        } @empty {
          <tr><td colspan="3" class="muted">Nothing yet.</td></tr>
        }
      </tbody>
    </table>
  `
})
export class AnalyticsComponent implements OnInit, OnDestroy {
  private api = inject(ApiService);
  private timer: ReturnType<typeof setInterval> | null = null;

  windowSeconds = signal(5);
  current = signal<OrderWindowRow | null>(null);
  closed = signal<OrderWindowRow[]>([]);
  summary = signal<Record<string, unknown>>({});

  ngOnInit() {
    this.tick();
    this.timer = setInterval(() => this.tick(), 1000);
  }

  ngOnDestroy() {
    if (this.timer) clearInterval(this.timer);
  }

  bars(): OrderWindowRow[] {
    // A chart with gaps is more truthful than one that quietly drops empty windows.
    const rows = this.closed();
    if (!rows.length) return [];
    const step = this.windowSeconds() * 1000;
    const first = new Date(rows[0].windowStart).getTime();
    const last = new Date(rows[rows.length - 1].windowStart).getTime();
    const out: OrderWindowRow[] = [];
    const byStart = new Map(rows.map(r => [new Date(r.windowStart).getTime(), r]));

    for (let at = first; at <= last; at += step) {
      out.push(byStart.get(at) ?? {
        windowStart: new Date(at).toISOString(),
        windowEnd: new Date(at + step).toISOString(),
        orderCount: 0, totalAmount: 0
      });
    }
    return out;
  }

  height(row: OrderWindowRow): number {
    const peak = Math.max(1, ...this.bars().map(b => b.orderCount));
    return Math.round((row.orderCount / peak) * 100);
  }

  tip(row: OrderWindowRow) {
    return `${new Date(row.windowStart).toLocaleTimeString()} — ${row.orderCount} order(s), ${row.totalAmount}`;
  }

  private tick() {
    this.api.analyticsStream(40).subscribe(stream => {
      this.windowSeconds.set(stream.windowSeconds);
      this.current.set(stream.current);
      this.closed.set(stream.closed);
    });
    this.api.analyticsSummary().subscribe(s => this.summary.set(s));
  }
}
