/* tslint:disable */
/* eslint-disable */

/**
 * The page calls this once the module is in, with the server's password if it has one. A JSPI
 * export, so the app's background work runs on fibers that wait on the network without holding
 * the page (`rune::task`). The password lives only in the kit's memory, which sends it as the
 * `Authorization` header: nothing stores or logs it.
 */
export function start(password?: string | null): Promise<void>;

export type InitInput = RequestInfo | URL | Response | BufferSource | WebAssembly.Module;

export interface InitOutput {
    readonly memory: WebAssembly.Memory;
    readonly start: (a: number, b: number) => void;
    readonly __wbg_jspi_task_poll: (a: number) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String__f32__f32__f32__alloc_42d2b33bd937efdb___vec__Vec_u32___true_: (a: number, b: number, c: number, d: number, e: number, f: number, g: number) => [number, number];
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String__alloc_42d2b33bd937efdb___string__String______true_: (a: number, b: number, c: number, d: number, e: number, f: number) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String__bool__true_: (a: number, b: number, c: number, d: number) => number;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String______true_: (a: number, b: number, c: number, d: number) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___js_sys_1b6a4b6b0a4d40c4___Array__web_sys_af2adfbe9fa3db78___features__gen_ResizeObserver__ResizeObserver______true_: (a: number, b: number, c: any, d: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___js_sys_1b6a4b6b0a4d40c4___Function_fn_wasm_bindgen_47777a4946495104___JsValue_____wasm_bindgen_47777a4946495104___sys__Undefined___js_sys_1b6a4b6b0a4d40c4___Function_fn_wasm_bindgen_47777a4946495104___JsValue_____wasm_bindgen_47777a4946495104___sys__Undefined_______true_: (a: number, b: number, c: any, d: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___js_sys_1b6a4b6b0a4d40c4___Function_fn_wasm_bindgen_47777a4946495104___JsValue_____wasm_bindgen_47777a4946495104___sys__Undefined___js_sys_1b6a4b6b0a4d40c4___Function_fn_wasm_bindgen_47777a4946495104___JsValue_____wasm_bindgen_47777a4946495104___sys__Undefined_______true__2: (a: number, b: number, c: any, d: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue__core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_47777a4946495104___JsError___true_: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___sys__JsNullable_wgpu_58a03c136bc053bb___backend__webgpu__webgpu_sys__gen_GpuError__GpuError___core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_47777a4946495104___JsError___true_: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___sys__JsNullable_wgpu_58a03c136bc053bb___backend__webgpu__webgpu_sys__gen_GpuError__GpuError___core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_47777a4946495104___JsError___true__21: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___sys__JsNullable_wgpu_58a03c136bc053bb___backend__webgpu__webgpu_sys__gen_GpuError__GpuError___core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_47777a4946495104___JsError___true__22: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___bool__wasm_bindgen_47777a4946495104___JsValue__true_: (a: number, b: number, c: number) => any;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___core_37ee0ce0c4cd57d5___option__Option_web_sys_af2adfbe9fa3db78___features__gen_Blob__Blob_______true_: (a: number, b: number, c: number) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true__10: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true__14: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true__17: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true__18: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true__20: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true__7: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wasm_bindgen_47777a4946495104___JsValue______true__9: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___web_sys_af2adfbe9fa3db78___features__gen_ErrorEvent__ErrorEvent______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___web_sys_af2adfbe9fa3db78___features__gen_ErrorEvent__ErrorEvent______true__15: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___web_sys_af2adfbe9fa3db78___features__gen_MessageEvent__MessageEvent______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___web_sys_af2adfbe9fa3db78___features__gen_PopStateEvent__PopStateEvent______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wgpu_58a03c136bc053bb___backend__webgpu__webgpu_sys__gen_GpuDeviceLostInfo__GpuDeviceLostInfo______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke___wgpu_58a03c136bc053bb___backend__webgpu__webgpu_sys__gen_GpuDeviceLostInfo__GpuDeviceLostInfo______true__13: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke_______true_: (a: number, b: number) => void;
    readonly wasm_bindgen_47777a4946495104___convert__closures_____invoke_______true__1_: (a: number, b: number) => void;
    readonly __wbindgen_malloc: (a: number, b: number) => number;
    readonly __wbindgen_realloc: (a: number, b: number, c: number, d: number) => number;
    readonly __wbindgen_exn_store: (a: number) => void;
    readonly __externref_table_alloc: () => number;
    readonly __wbindgen_externrefs: WebAssembly.Table;
    readonly __wbindgen_free: (a: number, b: number, c: number) => void;
    readonly __wbindgen_destroy_closure: (a: number, b: number) => void;
    readonly __externref_table_dealloc: (a: number) => void;
    readonly __wbindgen_start: () => void;
}

export type SyncInitInput = BufferSource | WebAssembly.Module;

/**
 * Instantiates the given `module`, which can either be bytes or
 * a precompiled `WebAssembly.Module`.
 *
 * @param {{ module: SyncInitInput }} module - Passing `SyncInitInput` directly is deprecated.
 *
 * @returns {InitOutput}
 */
export function initSync(module: { module: SyncInitInput } | SyncInitInput): InitOutput;

/**
 * If `module_or_path` is {RequestInfo} or {URL}, makes a request and
 * for everything else, calls `WebAssembly.instantiate` directly.
 *
 * @param {{ module_or_path: InitInput | Promise<InitInput> }} module_or_path - Passing `InitInput` directly is deprecated.
 *
 * @returns {Promise<InitOutput>}
 */
export default function __wbg_init (module_or_path?: { module_or_path: InitInput | Promise<InitInput> } | InitInput | Promise<InitInput>): Promise<InitOutput>;
