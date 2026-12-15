package khoa.script.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.client.Minecraft;

/** Private client actions used by script clicks. */
@Mixin(Minecraft.class)
public interface MinecraftAccess {
	/** Refreshes Minecraft.hitResult / crosshairPickEntity for the current camera. */
	@Invoker("pick")
	void khoa$pick(float partialTick);

	/** One right click / use, exactly what the use key does (private in vanilla). */
	@Invoker("startUseItem")
	void khoa$startUseItem();

	/** One left click / attack, exactly what the attack key does (private in vanilla). */
	@Invoker("startAttack")
	boolean khoa$startAttack();
}
