#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;
uniform samplerExternalOES sTexture;
uniform vec2 uViewSize;
uniform vec2 uFboSize;
// Sharp (viewfinder) rect in surface pixels. The blurred copy places the camera
// image inside it exactly like the sharp pass, so identity when full-surface.
uniform vec2 uSharpOrigin;
uniform vec2 uSharpSize;
// Per-tap maximum offset in VIEW pixels (screen space).
uniform vec2 uOffsetPx;
uniform float uCos;
uniform float uSin;
uniform bool mirror;
out vec4 Output;
// 1 when the camera labelled BT.709 limited-range frames as BT.601 full range.
uniform float uBt709Limited;
vec3 decodeBt709(vec3 c) {
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    float cb = (c.b - y) / 1.772 * (255.0 / 224.0);
    float cr = (c.r - y) / 1.402 * (255.0 / 224.0);
    y = (y - 16.0 / 255.0) * (255.0 / 219.0);
    return clamp(vec3(y + 1.5748 * cr, y - 0.1873 * cb - 0.4681 * cr, y + 1.8556 * cb), 0.0, 1.0);
}
void main() {
    vec2 scale = uViewSize / uFboSize;
    vec3 sum = vec3(0.0);
    float wsum = 0.0;
    for (int i = -8; i <= 8; i++) {
        // Screen-space tap, converted to the camera texture's sample coordinate.
        vec2 viewPx = gl_FragCoord.xy * scale + uOffsetPx * (float(i) / 8.0);
        vec2 rel = viewPx - uSharpOrigin;
        vec2 ndc = rel / max(uSharpSize, vec2(1.0)) * 2.0 - 1.0;
        vec2 q = vec2(ndc.x * uCos + ndc.y * uSin, -ndc.x * uSin + ndc.y * uCos);
        vec2 uv = vec2((1.0 + q.y) * 0.5, (q.x + 1.0) * 0.5);
        if (mirror)
            uv.y = 1.0 - uv.y;
        float w = exp(-0.5 * float(i * i) / 18.0);
        sum += texture(sTexture, clamp(uv, vec2(0.0), vec2(1.0))).rgb * w;
        wsum += w;
    }
    sum /= wsum;
    Output = vec4(uBt709Limited > 0.5 ? decodeBt709(sum) : sum, 1.0);
}
