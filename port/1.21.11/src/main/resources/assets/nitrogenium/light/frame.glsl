// Everything the shaders need to know about the current frame. Written once per frame (FrameUniforms.java),
// in the same order; only nfState.x differs between the stages of a frame.
#ifndef NITRO_AT
#define NITRO_AT(n) // newer versions of the game want a number on every value the stages pass
#endif
layout(std140) uniform NitroFrame {
    mat4 nfViewProj;      // position relative to the camera -> clip space, as the world is drawn (with jitter)
    mat4 nfInvViewProj;
    mat4 nfPrevViewProj;  // the same for the last frame without jitter; takes positions relative to THIS camera
    mat4 nfShadow[3];     // position relative to the camera -> shadow map (0..1 on every axis)
    vec4 nfCascade[3];    // x: size of a texel in blocks, y: depth range in blocks, z: half width in blocks, w of the three: colour of the moon - 1
    vec4 nfSun;           // direction to the sun, w: 1 if the shadow light is the sun, 0 if it is the moon
    vec4 nfLight;         // direction to the light that casts shadows, w: its fade near the horizon
    vec4 nfAxis;          // axis the sky turns around, w: its angle
    vec4 nfCamera;        // block position of the camera (x and z wrapped), w: seconds
    vec4 nfScreen;        // width, height, 1/width, 1/height
    vec4 nfState;         // x: 0 interface, 1 solid world, 2 world behind which the air is drawn, 3 hand; y: dimension; z: rain; w: moon phase
    vec4 nfRange;         // x: render distance in blocks, y: shadow distance, z: haze, w: border fog on/off
    vec4 nfMedium;        // x: camera in 0 air 1 water 2 lava 3 snow 4 blindness; y, z: the game's own fog start and end; w: sky light at the eye
    vec4 nfFogColor;      // the game's fog colour, linear; w: night vision
    vec4 nfHeld;          // colour of the light in the player's hand, w: its level 0..1
    vec4 nfLook;          // x: lamp light, y: light in full darkness, z: light through leaves, w: corner shading
    vec4 nfSunLook;       // x: strength of direct light, y: strength of light from the sky, z: softness of shadows, w: clouds' shadow
    vec4 nfWater;         // x: wave height, y: clarity, z: speed, w: strength of reflections
    vec4 nfWind;          // x: leaves, y: plants, z: speed, w: wet ground
    vec4 nfClouds;        // x: cover, y: base height, z: thickness, w: density
    vec4 nfJitter;        // xy: offset of this frame in uv, z: frame number, w: 1 if noise may change every frame
    vec4 nfPicture;       // x: size of a point of the finished picture as a part of one that is drawn; yz: its width and height
};
