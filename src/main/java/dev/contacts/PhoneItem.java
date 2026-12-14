package dev.contacts;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** Elde tutulan 3D Contacts esyasi. Sag tiklayinca telefonu acar. */
public class PhoneItem extends Item {
    public static Runnable openClientPhone = () -> {};

    public PhoneItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player user, InteractionHand hand) {
        if (level.isClientSide()) {
            openClientPhone.run();
        }
        return InteractionResult.SUCCESS;
    }
}
