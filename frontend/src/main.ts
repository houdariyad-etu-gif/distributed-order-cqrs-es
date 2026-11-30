import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { bootstrapApplication } from '@angular/platform-browser';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { AppComponent } from './app/app.component';
import { authInterceptor } from './app/core/auth.interceptor';
import { routes } from './app/app.routes';

bootstrapApplication(AppComponent, {
  providers: [
    provideRouter(routes, withComponentInputBinding()),
    // One interceptor for the whole app: a component that forgets to attach a token
    // is a bug that cannot happen, rather than one that fails at 401.
    provideHttpClient(withInterceptors([authInterceptor]))
  ]
}).catch(err => console.error(err));
