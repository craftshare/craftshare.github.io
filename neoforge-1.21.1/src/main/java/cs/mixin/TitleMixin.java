package cs.mixin;
import cs.Extras;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public class TitleMixin {
  @Inject(method="init",at=@At("TAIL"))
  private void cs(CallbackInfo ci){Extras.autoStart((Screen)(Object)this);}
}
