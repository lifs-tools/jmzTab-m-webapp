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
import { describe, expect, it } from 'vitest';

import { routeFromMessage } from './report-bridge';

const frame = {} as Window;
const good = { source: 'mztab-m-report', version: 1, type: 'route', hash: '#/smf/12' };

function msg(data: unknown, over: { origin?: string; source?: unknown } = {}): MessageEvent {
  return new MessageEvent('message', {
    data,
    origin: over.origin ?? 'null',
    source: ('source' in over ? over.source : frame) as MessageEventSource | null,
  });
}

describe('routeFromMessage', () => {
  it('accepts a route message from the frame', () => {
    expect(routeFromMessage(msg(good), frame)).toBe('#/smf/12');
  });

  it.each(['#/mtd/ms_run/1', '#/overview', '#/sml', '#/messages', '#/metadata'])('accepts %s', (hash) => {
    expect(routeFromMessage(msg({ ...good, hash }), frame)).toBe(hash);
  });

  it('rejects another source window', () => {
    expect(routeFromMessage(msg(good, { source: {} }), frame)).toBeNull();
  });

  it('rejects when there is no frame', () => {
    expect(routeFromMessage(msg(good), null)).toBeNull();
  });

  it('rejects a foreign origin', () => {
    expect(routeFromMessage(msg(good, { origin: 'http://evil.example' }), frame)).toBeNull();
  });

  it.each([
    ['source', { source: 'x' }],
    ['version', { version: 2 }],
    ['type', { type: 'navigate' }],
  ])('rejects a wrong %s', (_n, over) => {
    expect(routeFromMessage(msg({ ...good, ...over }), frame)).toBeNull();
  });

  it.each(['#/smf/0', '#/smf/1/2/3', '#/x', 'javascript:alert(1)', 42])('rejects the hash %s', (hash) => {
    expect(routeFromMessage(msg({ ...good, hash }), frame)).toBeNull();
  });

  it('rejects non-object data', () => {
    expect(routeFromMessage(msg(null), frame)).toBeNull();
    expect(routeFromMessage(msg('x'), frame)).toBeNull();
  });
});
