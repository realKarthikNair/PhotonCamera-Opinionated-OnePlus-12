#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;
uniform samplerExternalOES sTexture;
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
in vec2 texCoord;
void main() {
    vec2 uv = texCoord.xy;
    if (mirror)
        uv.y = 1.0 - uv.y;
    Output = texture(sTexture, uv);
    if (uBt709Limited > 0.5)
        Output.rgb = decodeBt709(Output.rgb);
}
