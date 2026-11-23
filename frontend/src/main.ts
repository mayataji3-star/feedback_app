import { Component } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';

@Component({
  selector: 'app-root',
  template: `
    <main>
      <h1>Café Feedback Board</h1>
      <a href="/api/health">Check backend and database health</a>
    </main>
  `,
  styles: `
    :host { display: block; color: #29201a; font: 1rem/1.6 Inter, system-ui, sans-serif; }
    main { max-width: 40rem; margin: 12vh auto; padding: 1.5rem; }
    h1 { line-height: 1.2; }
    a { color: #714123; }
  `,
})
class AppComponent {}

bootstrapApplication(AppComponent).catch(console.error);
