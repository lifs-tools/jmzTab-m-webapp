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
import { htmlReportAvailable } from './html-report';

const record = (over: Partial<ValidationRecord> = {}): ValidationRecord =>
  ({ id: 'abc', fileName: 'f.mzTab', status: 'FINISHED', mzTabVersion: '2.1.0-M', ...over }) as ValidationRecord;
const info = (engine: Record<string, unknown>, defaultLine = '2.0'): AppInfoDto =>
  ({ defaultLine, engines: [engine] }) as unknown as AppInfoDto;
const ENGINE = { line: '2.1', available: true, htmlReport: true };

describe('htmlReportAvailable', () => {
  it('is true for a finished 2.1 record on an engine with HTML reports', () => {
    expect(htmlReportAvailable(record(), info(ENGINE))).toBe(true);
  });
  it('is false while running', () => {
    expect(htmlReportAvailable(record({ status: 'RUNNING' }), info(ENGINE))).toBe(false);
  });
  it('is false when the engine has no HTML report', () => {
    expect(htmlReportAvailable(record(), info({ ...ENGINE, htmlReport: false }))).toBe(false);
  });
  it('is false when the engine is unavailable', () => {
    expect(htmlReportAvailable(record(), info({ ...ENGINE, available: false }))).toBe(false);
  });
  it('is false without app info', () => {
    expect(htmlReportAvailable(record(), undefined)).toBe(false);
  });
  it('uses the default line when the record has no version', () => {
    expect(htmlReportAvailable(record({ mzTabVersion: undefined }), info(ENGINE, '2.1'))).toBe(true);
    expect(htmlReportAvailable(record({ mzTabVersion: undefined }), info(ENGINE, '2.0'))).toBe(false);
  });
});
