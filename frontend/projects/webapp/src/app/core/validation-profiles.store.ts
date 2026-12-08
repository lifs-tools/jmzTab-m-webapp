/*
 * Copyright 2026 LIFS Tools Consortium.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { Injectable, Signal, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';

import { ValidationProfile } from '../api/models/validation-profile';
import { ValidationProfilesService } from '../api/services/validation-profiles.service';

/**
 * The validation profiles from `GET rest/v2/validation-profiles`, loaded once and shared by the
 * landing page and the validator form. Empty while loading and when the request fails. Loaded once per session;
 * a failure is not retried (as AppInfoStore).
 */
@Injectable({ providedIn: 'root' })
export class ValidationProfilesStore {
  private readonly api = inject(ValidationProfilesService);

  readonly profiles: Signal<ValidationProfile[]> = toSignal(
    this.api.listValidationProfiles().pipe(catchError(() => of([] as ValidationProfile[]))),
    { initialValue: [] as ValidationProfile[] },
  );
}
