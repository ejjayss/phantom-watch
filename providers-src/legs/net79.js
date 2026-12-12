  function captionUrl(proxy) {
    var m = /[?&]url=([^&]+)/.exec(proxy || '');
    if (!m) return proxy || '';
    try { return decodeURIComponent(m[1]); } catch (e) { return proxy; }
  }

  // netmirror clone, tmdb id in, signed mp4 cdn + srt captions out, cdn
  // 429s hard on bursts so one request and one shot per rung
  async function net79(ctx) {
    var cfg = ctx.cfg || {};
    var api = (cfg.api || 'https://net79.cc').replace(/\/+$/, '');
    var query = '?type=' + ctx.kind + (ctx.kind === 'tv'
      ? '&season=' + ctx.season + '&episode=' + ctx.episode : '');
    var body = await get(api + '/api/embed-tmdb/' + ctx.tmdbId + query, api + '/', 20);
    if (body === null) return empty();
    var root;
    try { root = JSON.parse(body); } catch (e) { return empty(); }
    if (root.noSource) return skipped();
    var subs = [];
    (root.captions || []).forEach(function (c) {
      var u = c && c.lang === 'en' ? captionUrl(c.url) : '';
      if (u.indexOf('http') === 0) subs.push({ label: c.name || 'English', url: u, src: 'net79' });
    });
    var formats = [];
    (root.streams || []).forEach(function (s) {
      var u = (s && s.url) || '';
      if (u.indexOf('http') !== 0) return;
      var h = parseInt(s.resolution, 10) || 0;
      var f = fmt(u, false, 'net79-' + (h > 0 ? h + 'p' : 'src'), h);
      f.enSubs = subs.length > 0;
      formats.push(f);
    });
    if (root.fallbackHls) {
      var fa = fmt(api + root.fallbackHls, true, 'net79-auto', 0);
      fa.enSubs = subs.length > 0;
      formats.push(fa);
    }
    formats.sort(function (a, b) { return b.height - a.height; });
    return { formats: formats, subs: subs };
  }

  // the site signs each call with a key built from a mask in its own chunk plus
  // a boot token, both only exist at run time so they are read out of the
  // shipped bundle once per site build
  var aaHost = 'https://mkissa.to', aaApi = 'https://api.mkissa.net', aaLane = 'k7';
  var aaEpochMs = 315360000000, aaGraceMs = 86400000, aaReqMs = 300000;
  var aaCookie = '';
  var aaCache = { cfg: null, key: null, epoch: 0, build: '', at: 0, cfgAt: 0 };
  // the resolver only answers this exact operation, its hash is part of the
  // signed token so a trimmed query fails server side
  var aaQuery = "\nquery(\n$showId: String!\n$translationType: VaildTranslationTypeEnumType!\n$episodeString: String!\n) {\nepisode(\nshowId: $showId\ntranslationType: $translationType\nepisodeString: $episodeString\n) {\nepisodeString\nuploadDate\nsourceUrls\nthumbnail\nnotes\nshow{\n\n\n_id\nname\nenglishName\nnativeName\nslugTime\n\nthumbnail\n\ntbObj {\n  u\n  sm\n  md\n  ts\n}\n\nlastEpisodeInfo\nlastEpisodeDate\ntype\nseason\nscore\nairedStart\navailableEpisodes\nepisodeDuration\nepisodeCount\nlastUpdateEnd\ncharacterCount\n\ndescription\nbroadcastInterval\nbanner\ncharacters\navailableEpisodesDetail\nnameOnlyString\ncharacters\nisAdult\nrelatedShows\nrelatedMangas\naltNames\ndisqusIds\n}\npageStatus{\n_id\nnotes\npageId\nshowId\n\nviews\nlikesCount\ncommentCount\ndislikesCount\nboostsCount\nreviewCount\nuserScoreCount\nuserScoreTotalValue\nuserScoreAverValue\nviewers{\nfirstViewers{\nviewCount\nlastWatchedDate\nuser{\n\n  _id\n  username\n  displayName\n  createdAt\n  picture\n  reputation\n  roleLevel\n\n  \n  brief\n  followerCount\n  followingCount\n  pDec\n  equippedBadgeKey\n  equippedBadge {\n    key\n    name\n    rank\n    iconPath\n    date\n  }\n  ugcContributorStats {\n    mediaEditReviewSubmitCount\n    mediaEditApprovedCount\n    mediaEditRejectedCount\n    mediaEditAppliedCount\n    mediaEditContributionPoints\n    mediaEditModContributionPoints\n  }\n\n  hideMe\n\n}\n}\nrecViewers{\nviewCount\nlastWatchedDate\nuser{\n\n  _id\n  username\n  displayName\n  createdAt\n  picture\n  reputation\n  roleLevel\n\n  \n  brief\n  followerCount\n  followingCount\n  pDec\n  equippedBadgeKey\n  equippedBadge {\n    key\n    name\n    rank\n    iconPath\n    date\n  }\n  ugcContributorStats {\n    mediaEditReviewSubmitCount\n    mediaEditApprovedCount\n    mediaEditRejectedCount\n    mediaEditAppliedCount\n    mediaEditContributionPoints\n    mediaEditModContributionPoints\n  }\n\n  hideMe\n\n}\n}\n}\n\n}\nepisodeInfo{\nnotes\nthumbnails\n\ntbObj {\n  u\n  sm\n  md\n  ts\n}\n\nvidInforssub\nuploadDates\nvidInforsdub\nvidInforsraw\ndescription\n}\nversionFix\n}\n}\n";

