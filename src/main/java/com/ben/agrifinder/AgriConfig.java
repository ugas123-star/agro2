package com.ben.agrifinder;
import net.minecraftforge.common.ForgeConfigSpec;
public final class AgriConfig {
 public enum TeleportMode { ALL_MODES, CREATIVE_OR_OP, DISABLED }
 public static final ForgeConfigSpec SPEC; public static final ForgeConfigSpec.IntValue MAX_SCAN_RANGE,REFRESH_SECONDS,RESULT_CAP; public static final ForgeConfigSpec.EnumValue<TeleportMode> TELEPORT_MODE;
 static { ForgeConfigSpec.Builder b=new ForgeConfigSpec.Builder(); b.push("general"); MAX_SCAN_RANGE=b.defineInRange("maxScanRange",700,32,2048); REFRESH_SECONDS=b.defineInRange("refreshSeconds",3,1,60); RESULT_CAP=b.defineInRange("resultCap",100,1,500); TELEPORT_MODE=b.defineEnum("teleportMode",TeleportMode.ALL_MODES); b.pop(); SPEC=b.build(); }
 private AgriConfig(){}
}
