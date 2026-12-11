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

/** The hashes the HTML report's viewer announces: a view, optionally an element and a 1-based row/instance number. */
export const ROUTE_HASH = /^#\/(overview|messages|metadata|sml|smf|sme|mtd)(\/[a-z_]+)?(\/[1-9][0-9]*)?$/;

/**
 * The report's route from a `message` event, or null when the event is not a route message of the report in
 * `frame`. The report runs in a sandbox without allow-same-origin, so its origin is the string "null"; the
 * source window is what ties the message to our frame.
 */
export function routeFromMessage(event: MessageEvent, frame: Window | null): string | null {
  if (!frame || event.source !== frame || event.origin !== 'null') return null;
  const data: unknown = event.data;
  if (typeof data !== 'object' || data === null) return null;
  const d = data as Record<string, unknown>;
  if (d['source'] !== 'mztab-m-report' || d['version'] !== 1 || d['type'] !== 'route') return null;
  const hash = d['hash'];
  return typeof hash === 'string' && ROUTE_HASH.test(hash) ? hash : null;
}
