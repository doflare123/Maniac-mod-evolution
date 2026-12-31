package org.example.maniacrevolution.atmosphere;

import net.minecraftforge.common.ForgeConfigSpec;
import org.example.maniacrevolution.settings.GraphicsMode;

public final class AtmosphereConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.EnumValue<GraphicsMode> QUALITY;
    public static final ForgeConfigSpec.BooleanValue BAKED_LIGHTS;
    public static final ForgeConfigSpec.DoubleValue DISTORTION;

    static {
        var builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("Enable local Veil post-processing. The match sight limit remains when disabled.").define("enabled", true);
        QUALITY = builder.defineEnum("quality", GraphicsMode.NORMAL);
        BAKED_LIGHTS = builder.define("bakedLights", true);
        DISTORTION = builder.comment("Comfort setting for distortion, grain and sanity pulses.")
                .defineInRange("distortionStrength", 1.0, 0.0, 1.0);
        SPEC = builder.build();
    }

    private AtmosphereConfig() {}
}
