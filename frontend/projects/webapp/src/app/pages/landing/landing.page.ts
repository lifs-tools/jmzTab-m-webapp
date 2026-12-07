import { ChangeDetectionStrategy, Component, computed, inject, linkedSignal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatTabsModule } from '@angular/material/tabs';
import { catchError, of } from 'rxjs';

import { ExampleDto } from '../../api/models/example-dto';
import { ExamplesService } from '../../api/services/examples.service';
import { quietRequest } from '../../core/http-error.interceptor';
import { AppInfoStore } from '../../core/app-info.store';
import { availableLines } from '../../core/mztab-version';
import { ValidationProfilesStore } from '../../core/validation-profiles.store';
import { AboutMzTabmComponent } from './about-mztabm.component';
import { ExamplesCardComponent } from './examples-card.component';
import { ValidatorFormComponent } from './validator-form.component';

/** Landing page: hero, the validator form, example files, links for scripts and a short section on mzTab-M. */
@Component({
  selector: 'app-landing-page',
  imports: [MatTabsModule, ValidatorFormComponent, ExamplesCardComponent, AboutMzTabmComponent],
  templateUrl: './landing.page.html',
  styleUrl: './landing.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LandingPage {
  private readonly form = viewChild.required(ValidatorFormComponent);
  private readonly appInfo = inject(AppInfoStore);

  protected readonly retentionDays = computed(() => this.appInfo.info()?.retentionDays);
  protected readonly defaultLine = computed(() => this.appInfo.info()?.defaultLine);
  protected readonly profiles = inject(ValidationProfilesStore).profiles;

  /** Lines with an available engine, newest first; a tab bar needs at least two. */
  protected readonly lines = computed(() => availableLines(this.appInfo.info()?.engines));
  protected readonly showTabs = computed(() => this.lines().length >= 2);
  protected readonly selected = linkedSignal(() => this.lines()[0] ?? null);
  /** The line the example files are shown for; without a tab bar, the server default. */
  protected readonly shownLine = computed(() => (this.showTabs() ? this.selected() : this.defaultLine()));
  protected readonly examples = toSignal(
    inject(ExamplesService)
      .listExamples(undefined, quietRequest())
      .pipe(catchError(() => of([] as ExampleDto[]))),
    { initialValue: [] as ExampleDto[] },
  );

  /** A chosen file moves the tab to its line, when that line has a tab. */
  protected onFileLine(line: string): void {
    if (this.lines().includes(line)) this.selected.set(line);
  }

  protected validateExample(example: ExampleDto): void {
    if (example.id) this.form().validateExample(example.id, example.mzTabVersion);
  }
}
