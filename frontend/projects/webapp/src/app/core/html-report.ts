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
import { AppInfoDto } from '../api/models/app-info-dto';
import { ValidationRecord } from '../api/models/validation-record';
import { lineOf } from './mztab-version';

/**
 * Whether the jmzTab-m HTML report can be offered for a validation: it is finished, and the engine of its
 * version line (the default line when the record carries no version) is up and renders HTML reports.
 */
export function htmlReportAvailable(record: ValidationRecord, info: AppInfoDto | undefined): boolean {
  if (record.status !== 'FINISHED' || !info) return false;
  const line = lineOf(record.mzTabVersion) ?? info.defaultLine;
  const engine = info.engines?.find((e) => e.line === line);
  return !!engine?.available && !!engine.htmlReport;
}
