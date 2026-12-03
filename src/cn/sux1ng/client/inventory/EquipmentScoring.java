package cn.sux1ng.client.inventory;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;

public final class EquipmentScoring {
    private EquipmentScoring() {}

    public static double sword(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemSword)) return 0;
        double damage = 0;
        for (AttributeModifier modifier : stack.getAttributeModifiers().get(
                SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName())) {
            if (modifier.getOperation() == 0) damage += modifier.getAmount();
        }
        return 1 + damage + 1.25 * level(stack, Enchantment.sharpness)
                + 0.20 * level(stack, Enchantment.fireAspect) + durability(stack);
    }

    public static double bow(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemBow)) return 0;
        return 1 + level(stack, Enchantment.power) + 0.30 * level(stack, Enchantment.punch)
                + 0.25 * level(stack, Enchantment.flame) + 0.20 * level(stack, Enchantment.infinity) + durability(stack);
    }

    public static double pickaxe(ItemStack stack) {
        return valid(stack) && stack.getItem() instanceof ItemPickaxe
                ? stack.getStrVsBlock(Blocks.stone) + level(stack, Enchantment.efficiency) + durability(stack) : 0;
    }

    public static double axe(ItemStack stack) {
        return valid(stack) && stack.getItem() instanceof ItemAxe
                ? stack.getStrVsBlock(Blocks.planks) + level(stack, Enchantment.efficiency) + durability(stack) : 0;
    }

    public static double shovel(ItemStack stack) {
        return valid(stack) && stack.getItem() instanceof ItemSpade
                ? stack.getStrVsBlock(Blocks.dirt) + level(stack, Enchantment.efficiency) + durability(stack) : 0;
    }

    public static double fishingRod(ItemStack stack) {
        return valid(stack) && stack.getItem() == Items.fishing_rod ? 1 + durability(stack) : 0;
    }

    public static double shears(ItemStack stack) {
        return valid(stack) && stack.getItem() == Items.shears
                ? 1 + level(stack, Enchantment.efficiency) + durability(stack) : 0;
    }

    public static double food(ItemStack stack) {
        if (!valid(stack)) return 0;
        Item item = stack.getItem();
        if (!(item instanceof ItemFood) || item == Items.golden_apple || item == Items.rotten_flesh
                || item == Items.poisonous_potato || item == Items.spider_eye
                || item == Items.fish && stack.getMetadata() == 3) return 0;
        ItemFood food = (ItemFood) item;
        return food.getHealAmount(stack) + food.getSaturationModifier(stack) + stack.stackSize * 0.01;
    }

    public static double throwable(ItemStack stack) {
        if (!valid(stack)) return 0;
        Item item = stack.getItem();
        if (item == Items.fishing_rod) return 32 + durability(stack);
        return item == Items.snowball || item == Items.egg ? stack.stackSize : 0;
    }

    public static double armor(ItemStack stack, int type, boolean projectileMode) {
        if (!valid(stack) || stack.getMaxDamage() - stack.getItemDamage() <= 0
                || !(stack.getItem() instanceof net.minecraft.item.ItemArmor)) return 0;
        net.minecraft.item.ItemArmor armor = (net.minecraft.item.ItemArmor) stack.getItem();
        if (armor.armorType != type) return 0;
        int remaining = stack.getMaxDamage() - stack.getItemDamage();
        double protection = EnchantmentHelper.getEnchantmentLevel(Enchantment.protection.effectId, stack) * 2.0;
        int projectile = EnchantmentHelper.getEnchantmentLevel(Enchantment.projectileProtection.effectId, stack);
        return armor.damageReduceAmount * 4.0 + protection + projectile * (projectileMode ? 3.0 : 0.25)
                + Math.min(remaining, 1000) * 0.001;
    }

    public static boolean isJunk(ItemStack stack) {
        if (!valid(stack)) return false;
        Item item = stack.getItem();
        return item == Items.rotten_flesh || item == Items.poisonous_potato || item == Items.spider_eye
                || item == Items.stick || item == Items.flint || item == Items.wheat_seeds;
    }

    private static boolean valid(ItemStack stack) {
        return stack != null && stack.stackSize > 0;
    }

    private static int level(ItemStack stack, Enchantment enchantment) {
        return EnchantmentHelper.getEnchantmentLevel(enchantment.effectId, stack);
    }

    private static double durability(ItemStack stack) {
        return stack.getMaxDamage() <= 0 ? 0 : 0.01 * (1 - stack.getItemDamage() / (double) stack.getMaxDamage());
    }
}
