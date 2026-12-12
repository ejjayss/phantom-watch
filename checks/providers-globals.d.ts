// bridge injected by every host before providers.js evaluates
declare const pw: {
    http(id: string, json: string): void;
    done(id: string, out: string): void;
    fail(id: string, msg: string): void;
    log(msg: string): void;
    voe?(id: string, code: string): void;
    exec?(id: string, code: string): void;
};

interface TimeRange {
    start: number;
    end: number;
}

interface Format {
    url: string;
    isHls: boolean;
    label: string;
    height: number;
    english?: boolean;
    referer?: string;
    enSubs?: boolean;
    enAudio?: boolean;
    headers?: Record<string, string>;
    dub?: string;
    subs?: Sub[];
    intro?: TimeRange;
    outro?: TimeRange;
    recap?: TimeRange;
}

interface Sub {
    label: string;
    url: string;
    src?: string;
    direct?: boolean;
}

interface Ctx {
    tmdbId?: string;
    kind?: string;
    season?: string;
    episode?: string;
    title?: string;
    imdb?: string;
    cfg?: any;
    tmdbKey?: string;
    tmdbBase?: string;
    http?: (req: any) => Promise<any>;
    log?: (msg: string) => void;
}

interface LegResult {
    formats?: Format[];
    subs?: Sub[];
    skipped?: boolean;
}

type LegFn = (ctx: Ctx) => Promise<LegResult>;

interface PipelineOut {
    formats: Format[];
    subs: Sub[];
    pick: Format;
    usable: Sub[];
}

interface Window {
    __pwBridge: any;
    __pwRank: any;
    __pwSkip: any;
    __pwPipeline: any;
    __pwTopTier: any;
    __pwSubsFor: any;
    __pwHttp: any;
    __pwNormalize: any;
    __pwSort: any;
    __pwRun: any;
}
