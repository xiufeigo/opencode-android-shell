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
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___f64______true_: (a: number, b: number, c: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___u8__u32__f32__f32______true_: (a: number, b: number, c: number, d: number, e: number, f: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String__f32__f32__f32__alloc_42d2b33bd937efdb___vec__Vec_u32___true_: (a: number, b: number, c: number, d: number, e: number, f: number, g: number) => [number, number];
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___u32__u32__u32__u32__u32__u32__true_: (a: number, b: number, c: number, d: number, e: number, f: number, g: number) => number;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___u32__u32__u32__u32__u32__u64__true_: (a: number, b: number, c: number, d: number, e: number, f: number, g: number) => bigint;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String__alloc_42d2b33bd937efdb___string__String______true_: (a: number, b: number, c: number, d: number, e: number, f: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___bool__alloc_42d2b33bd937efdb___string__String______true_: (a: number, b: number, c: number, d: number, e: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___bool__wasm_bindgen_e936ba3d9b80bf2___JsValue__bool______true_: (a: number, b: number, c: number, d: any, e: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String__bool__true_: (a: number, b: number, c: number, d: number) => number;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___i32__i32__i32__true_: (a: number, b: number, c: number, d: number) => number;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___alloc_42d2b33bd937efdb___string__String______true_: (a: number, b: number, c: number, d: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___js_sys_9940adc0875bbf83___Array__web_sys_be48d95ed414f00b___features__gen_ResizeObserver__ResizeObserver______true_: (a: number, b: number, c: any, d: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___js_sys_9940adc0875bbf83___Function_fn_wasm_bindgen_e936ba3d9b80bf2___JsValue_____wasm_bindgen_e936ba3d9b80bf2___sys__Undefined___js_sys_9940adc0875bbf83___Function_fn_wasm_bindgen_e936ba3d9b80bf2___JsValue_____wasm_bindgen_e936ba3d9b80bf2___sys__Undefined_______true_: (a: number, b: number, c: any, d: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___js_sys_9940adc0875bbf83___Function_fn_wasm_bindgen_e936ba3d9b80bf2___JsValue_____wasm_bindgen_e936ba3d9b80bf2___sys__Undefined___js_sys_9940adc0875bbf83___Function_fn_wasm_bindgen_e936ba3d9b80bf2___JsValue_____wasm_bindgen_e936ba3d9b80bf2___sys__Undefined_______true__2: (a: number, b: number, c: any, d: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___js_sys_9940adc0875bbf83___Uint8Array__bool______true_: (a: number, b: number, c: any, d: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___js_sys_9940adc0875bbf83___Uint8Array__bool______true__1_: (a: number, b: number, c: any, d: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue__core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_e936ba3d9b80bf2___JsError___true_: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___sys__JsNullable_wgpu_843c4360a3c88bc1___backend__webgpu__webgpu_sys__gen_GpuError__GpuError___core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_e936ba3d9b80bf2___JsError___true_: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___sys__JsNullable_wgpu_843c4360a3c88bc1___backend__webgpu__webgpu_sys__gen_GpuError__GpuError___core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_e936ba3d9b80bf2___JsError___true__32: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___sys__JsNullable_wgpu_843c4360a3c88bc1___backend__webgpu__webgpu_sys__gen_GpuError__GpuError___core_37ee0ce0c4cd57d5___result__Result_____wasm_bindgen_e936ba3d9b80bf2___JsError___true__33: (a: number, b: number, c: any) => [number, number];
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___bool__wasm_bindgen_e936ba3d9b80bf2___JsValue__true_: (a: number, b: number, c: number) => any;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___bool______true_: (a: number, b: number, c: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___bool______true__1_: (a: number, b: number, c: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___core_37ee0ce0c4cd57d5___option__Option_web_sys_be48d95ed414f00b___features__gen_Blob__Blob_______true_: (a: number, b: number, c: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1__14: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1__16: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1__18: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1__22: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1__25: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1__27: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wasm_bindgen_e936ba3d9b80bf2___JsValue______true__1__31: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___web_sys_be48d95ed414f00b___features__gen_ErrorEvent__ErrorEvent______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___web_sys_be48d95ed414f00b___features__gen_ErrorEvent__ErrorEvent______true__23: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___web_sys_be48d95ed414f00b___features__gen_Event__Event______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___web_sys_be48d95ed414f00b___features__gen_MessageEvent__MessageEvent______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___web_sys_be48d95ed414f00b___features__gen_MessageEvent__MessageEvent______true__26: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___web_sys_be48d95ed414f00b___features__gen_PopStateEvent__PopStateEvent______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wgpu_843c4360a3c88bc1___backend__webgpu__webgpu_sys__gen_GpuDeviceLostInfo__GpuDeviceLostInfo______true_: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke___wgpu_843c4360a3c88bc1___backend__webgpu__webgpu_sys__gen_GpuDeviceLostInfo__GpuDeviceLostInfo______true__21: (a: number, b: number, c: any) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke_______true_: (a: number, b: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke_______true__1_: (a: number, b: number) => void;
    readonly wasm_bindgen_e936ba3d9b80bf2___convert__closures_____invoke_______true__2_: (a: number, b: number) => void;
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
