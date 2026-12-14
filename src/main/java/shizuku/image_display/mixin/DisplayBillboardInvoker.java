package shizuku.image_display.mixin;

import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Opens the billboard constraint of a vanilla display entity.
 *
 * <p>{@code Display} keeps that constraint in its entity data and only has private methods to
 * read and write it. The image display entity needs both: its settings screen shows the current
 * value, and the server applies the one a player picked. The constraint itself stays vanilla, so
 * {@code /summon} and {@code /data} keep working on it as they do for the other display entities.
 */
@Mixin(Display.class)
public interface DisplayBillboardInvoker {

    @Invoker("setBillboardConstraints")
    void imageDisplay$setBillboardConstraints(Display.BillboardConstraints constraints);

    @Invoker("getBillboardConstraints")
    Display.BillboardConstraints imageDisplay$getBillboardConstraints();
}
