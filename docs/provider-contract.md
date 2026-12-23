# Provider contract

Provider leg sources live under `providers-src/`; `node scripts/build_providers.mjs`
bundles them into `app/src/main/assets/providers.js`. The bundle runs inside a
WebView (`https://phantom.local/`, no network loads from the page itself) and
talks to the app through the `pw` bridge.

## Bridge

```js
window.pw = {
  http(id, reqJson),  // app performs the request
  exec(id, code),     // sandboxed WebView, network blocked, no bridge
  voe(id, code),      // native voe.sx extractor
  done(id, resultJson),
  fail(id, message),
  log(message),
};
```

`http` request fields: `url` (required), `referer`, `headers` (object),
`method` (default `GET`), `body`, `contentType`, `timeout` (1..20 s).
The app answers with `{ code, headers, body }` or `{ error }`. Response
`headers` values are arrays of strings.

## Running a leg

```js
window.__pwRun(id, legName, argsJson)
```

`args` carries `tmdbId`, `kind` (`movie`/`tv`), `season`, `episode`, `title`,
`imdb` (passed for `vap` and `vidora`; only `vap` reads it), `tmdbKey`,
`tmdbBase`, `cfg` (the leg entry from `providers.json` without `enabled`), plus
`http` and `log` helpers.

The leg answers with `{ formats, subs }`:

```js
formats: [{ url, isHls, label, height, english, referer, headers?, enSubs, enAudio,
            dub?, subs?, intro?, outro? }]
subs:    [{ label, url, src }]
```

`VideoFormat` also declares a `recap` field. The current script never sets it,
and `Providers.formatsOf` does not map it.

`label` must start with the leg name (`vidlink-…`). A subtitle binds when its
`src` is empty or matches the start of the format label, except `rock-` formats
never bind subs.

A leg that cannot serve the title answers `{ formats: [], subs: [], skipped: true }`.
The app leaves skipped legs out of the telemetry; `scripts/probe.js` treats them as
skips, not failures. This rule exists because titles with live action used to
report paradise as down and set off outage alerts that were not real.

The `pinoy` leg calls a native `pw.voe(id, code)` extractor for voe.sx embeds.
`JsProviders.Bridge` implements it on Android. Node probe and CI do not, so
titles with only a voe embed skip there; `pinoy` pages with an abstream embed
still resolve.

## Helpers the rest of the stack uses

| Function | Purpose |
|---|---|
| `__pwRank(formats, prefs?)` | canonical pick order, returns a new sorted array |
| `__pwSkip(leg, ctx)` | true when the leg cannot serve this title |
| `__pwSort(id, formatsJson, prefsJson)` | bridge variant of `__pwRank`, answers `{ order: [url…] }` |

### Pick order

`rankOf` has two branches:

- Default (`prefQualities` empty or starting with `0`): real height before
  pseudo height; sub cut before dub cut unless `prefAudio === 2`; dub language
  match against `prefAudioLangs`; English subtitles; height descending; English
  subtitles with verified English audio; fixed rung before adaptive (`-auto`);
  `english !== false`.
- With a quality order (`prefQuality` / `prefQualities`): real height;
  sub/dub preference; audio language score; known height (`> 0`);
  nearest rung score in the quality order; 1080p+ with English subtitles;
  fixed before adaptive; English subtitles; English subtitles with English
  audio; `english !== false`; height descending.

The app calls `__pwSort` with saved prefs; `scripts/probe.js` calls `__pwRank`
without prefs. The Kotlin fallback in
`app/src/main/java/dev/phantomwatch/provider/FormatOrder.kt` implements only
the default order without prefs. Both are pinned on that default order by
`app/src/test/resources/pick_order.txt`.

### Skip rules

| Leg | Skipped when |
|---|---|
| `vap` | no IMDb id |
| `paradise` | not a TV show, or not season 1, or no title |
| `allanime` | no TMDB key, or no animation genre in the TMDB genre list |
| `hianime` | no animation genre in the TMDB genre list |
| `pinoy` | voe.sx embed when `cfg.voe` is false or `pw.voe` is unavailable |

`vap`, `paradise` and the key check for `allanime` live in `__pwSkip`. The
animation checks run inside the `hianime` and `allanime` legs and read genre id
16 from TMDB. The `pinoy` skip lives inside the leg, after checking for an
abstream embed.

## Adding a provider

1. Add the leg function under `providers-src/legs/`, include it in
   `scripts/build_providers.mjs`, and register it in the `legs` map in
   `providers-src/tail.js`. Run `node scripts/build_providers.mjs`.
2. Add a `legs.<name>` entry to `providers.json` (host, keys, `enabled`).
3. Label the formats `<name>-…` and set `src: <name>` on its subtitles.
4. `python3 checks/quality.py`, `node scripts/build_providers.mjs --check`, and
   `node --test tests/*.test.mjs`.
5. `node scripts/probe.js`: the new leg shows up in the report.
6. Sign and deploy the bundle (`scripts/sign_config.py --version N`).

Anything that needs new headers, a POST body or a different content type fits
the bridge already. Anything native (DRM, a new protocol, a new permission)
still needs an APK.
