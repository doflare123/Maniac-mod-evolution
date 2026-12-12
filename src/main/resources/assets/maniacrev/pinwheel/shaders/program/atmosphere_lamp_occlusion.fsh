#include veil:deferred_utils
#include maniacrev:atmosphere_uniforms
#include maniacrev:atmosphere_color
#include maniacrev:atmosphere_lighting

out float blocked;

// Each column is a light slot and each row is one quadrature point of that slot.
void main() {
    int index = int(gl_FragCoord.x);
    int tap = int(gl_FragCoord.y);
    blocked = 0.0;
    if (Active < 0.5 || ContactShadows <= 0.5 || index >= LightCount || index < HandLightCount) return;
    if (tap >= sourceTaps(index)) return;
    // Apply the original threshold before storing the binary result in R8.
    blocked = screenOcclusion(sourcePoint(index, tap), 0.9, 1.4, index) > 0.001 ? 1.0 : 0.0;
}
