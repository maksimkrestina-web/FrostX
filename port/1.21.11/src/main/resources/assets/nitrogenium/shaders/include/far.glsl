layout(std140) uniform FarView {
    mat4 Camera;      // from places around the camera to the screen
    mat4 SunCamera;   // map: the same for the sun. World: from the screen back to places around the camera
    vec4 Sun;         // map: where it is; whether there are shadows. World: planes of the game's depth; corners; blur
    vec4 SunLight;    // map: colour. World: where the near world ends; 0; where plants end. Both: how far one sees
    vec4 SkyLight;    // map: colour. World: block of the camera, again from 0 every 128 chunks; up to where corners are shaded in the shapes. Both: nearest depth
    vec4 LampLight;   // map: colour; farthest depth
    vec4 Lens;        // width and height at distance 1; size in points
    vec4 More;        // time; size of the scene (world: how far water mirrors the land); size of a shadow point (world: turn of the noise); points for one
};
