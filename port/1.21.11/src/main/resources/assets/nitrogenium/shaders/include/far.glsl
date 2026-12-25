layout(std140) uniform FarView {
    mat4 Camera;      // from places around the camera to the screen
    mat4 SunCamera;   // the same for the sun
    vec4 Sun;         // map: where it is; whether there are shadows. World: planes of the game's depth; corners; blur
    vec4 SunLight;    // map: colour. World: where the near world ends; plain water. Both: how far one sees
    vec4 SkyLight;    // map: colour; nearest depth
    vec4 LampLight;   // map: colour; farthest depth
    vec4 Lens;        // width and height at distance 1; size in points
    vec4 More;        // time; size of the scene; size of a shadow point; points for one
};
