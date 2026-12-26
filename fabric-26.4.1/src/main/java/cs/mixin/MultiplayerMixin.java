package cs.mixin;
import cs.Hub;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(JoinMultiplayerScreen.class)
public abstract class MultiplayerMixin extends Screen {
  protected MultiplayerMixin(Component t){super(t);}
  @Inject(method="init",at=@At("TAIL"))
  private void cs(CallbackInfo ci){
    addRenderableWidget(Button.builder(Component.literal("CraftShare"),b->minecraft.gui.setScreen(new Hub(this))).bounds(width/2+160,37,80,20).build());
  }
}
