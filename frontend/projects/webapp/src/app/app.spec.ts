import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { App } from './app';
import { ValidationsService } from './api/services/validations.service';

@Component({ template: '' })
class Blank {}

describe('App', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([
          { path: 'plain', component: Blank },
          { path: 'full', component: Blank, data: { hideFooter: true } },
          { path: 'denied', component: Blank, canActivate: [() => false] },
          {
            path: 'broken',
            component: Blank,
            resolve: {
              x: () => {
                throw new Error('boom');
              },
            },
          },
        ]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('renders the app bar, the router outlet in main, and the footer', async () => {
    const fixture = TestBed.createComponent(App);
    await TestBed.inject(Router).navigateByUrl('/plain');
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-bar')).toBeTruthy();
    expect(compiled.querySelector('main router-outlet')).toBeTruthy();
    expect(compiled.querySelector('app-site-footer')).toBeTruthy();
  });

  it('shows no footer before the first navigation has ended', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).querySelector('app-site-footer')).toBeNull();
  });

  it('hides the footer on a route with hideFooter and shows it elsewhere', async () => {
    const fixture = TestBed.createComponent(App);
    const router = TestBed.inject(Router);
    const el = fixture.nativeElement as HTMLElement;
    await router.navigateByUrl('/full');
    await fixture.whenStable();
    expect(el.querySelector('app-site-footer')).toBeNull();
    await router.navigateByUrl('/plain');
    await fixture.whenStable();
    expect(el.querySelector('app-site-footer')).toBeTruthy();
  });

  it.each(['/denied', '/broken'])(
    'shows the footer when the first navigation to %s is cancelled or fails',
    async (url) => {
      const fixture = TestBed.createComponent(App);
      await TestBed.inject(Router)
        .navigateByUrl(url)
        .catch(() => false);
      await fixture.whenStable();
      expect((fixture.nativeElement as HTMLElement).querySelector('app-site-footer')).toBeTruthy();
    },
  );

  it('still renders when app info fails to load', async () => {
    const fixture = TestBed.createComponent(App);
    TestBed.inject(HttpTestingController)
      .expectOne((r) => r.url.endsWith('rest/v2/app-info'))
      .flush('down', { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();
    await TestBed.inject(Router).navigateByUrl('/plain');
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-site-footer')?.textContent).toContain(
      'LIFS Tools Consortium',
    );
    expect(document.querySelector('script[src*="matomo.js"]')).toBeNull();
  });

  it('has the generated API client', () => {
    expect(ValidationsService).toBeDefined();
  });
});
