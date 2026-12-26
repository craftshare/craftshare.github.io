package cs.mixin;
import cs.Host;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Minecraft.class)
public class QuitMixin {
  @Inject(method="stop",at=@At("HEAD"),cancellable=true)
  private void cs(CallbackInfo ci){if(Host.holdQuit())ci.cancel();}
}
