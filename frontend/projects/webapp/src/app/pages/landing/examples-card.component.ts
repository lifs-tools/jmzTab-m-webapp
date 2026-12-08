import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';

import { ExampleDto } from '../../api/models/example-dto';
import { ValidationProfile } from '../../api/models/validation-profile';
import { lineOf } from '../../core/mztab-version';

const MAX_SHOWN = 6;

/** Compact list of example files of one mzTab-M version line for the landing page. */
@Component({
  selector: 'app-examples-card',
  imports: [MatButtonModule, RouterLink],
  templateUrl: './examples-card.component.html',
  styleUrl: './examples-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExamplesCardComponent {
  readonly examples = input<readonly ExampleDto[]>([]);
  /** Only entries of this line are shown; all while it is unknown (app info not loaded). */
  readonly line = input<string | null | undefined>(null);
  /** Catalog profiles; those of the line offer their mapping file for download. */
  readonly profiles = input<readonly ValidationProfile[]>([]);
  readonly validate = output<ExampleDto>();

  private readonly ofLine = computed(() => {
    const line = this.line();
    return line ? this.examples().filter((e) => lineOf(e.mzTabVersion) === line) : this.examples();
  });
  /** Example files, capped; mapping entries never take a slot. */
  protected readonly shown = computed(() =>
    this.ofLine()
      .filter((e) => e.section === 'example')
      .slice(0, MAX_SHOWN),
  );
  /** Mapping files are download-only (no Validate action). */
  protected readonly mappings = computed(() => this.ofLine().filter((e) => e.section === 'mapping'));
  /** Catalog profiles of the line (all while the line is unknown). */
  protected readonly catalogMappings = computed(() => {
    const line = this.line();
    return line ? this.profiles().filter((p) => p.mzTabVersions?.some((v) => lineOf(v) === line)) : this.profiles();
  });

  /** Relative to `<base href>`, so it works under any servlet context path; as on the Examples page. */
  protected mappingUrl(p: ValidationProfile): string {
    return `rest/v2/validation-profiles/${encodeURIComponent(p.id ?? '')}/${encodeURIComponent(p.version ?? '')}/mapping`;
  }
}
