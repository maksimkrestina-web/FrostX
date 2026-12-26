layout(std140) uniform FarTile {
    vec4 Corner;      // from the camera; size of a column
    vec4 Grid;        // corner in blocks, again from 0 every 128 chunks; whether chunks of the game lie in it; how much of it is there
};
