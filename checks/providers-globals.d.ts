// bridge injected by every host before providers.js evaluates
declare const pw: {
    http(id: string, json: string): void;
    done(id: string, out: string): void;
    fail(id: string, msg: string): void;
    log(msg: string): void;
    voe?(id: string, code: string): void;
    exec?(id: string, code: string): void;
};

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
