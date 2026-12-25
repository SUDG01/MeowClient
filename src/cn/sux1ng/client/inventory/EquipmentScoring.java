package cn.sux1ng.client.inventory;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;

import java.util.List;

public final class EquipmentScoring {
    private EquipmentScoring() {}

    public static double sword(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemSword)) return 0;
        double damage = 0;
        for (AttributeModifier modifier : stack.getAttributeModifiers().get(
                SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName())) {
            if (modifier.getOperation() == 0) damage += modifier.getAmount();
        }
        return 1.0 + damage
                + 1.25 * level(stack, Enchantment.sharpness)
                + 0.35 * level(stack, Enchantment.fireAspect)
                + 0.25 * level(stack, Enchantment.knockback)
                + 0.10 * level(stack, Enchantment.unbreaking)
                + durability(stack);
    }

    public static double bow(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemBow)) return 0;
        return 1.0 + level(stack, Enchantment.power)
                + 0.35 * level(stack, Enchantment.punch)
                + 0.25 * level(stack, Enchantment.flame)
                + 0.25 * level(stack, Enchantment.infinity)
                + 0.10 * level(stack, Enchantment.unbreaking)
                + durability(stack);
    }

    public static double pickaxe(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemPickaxe)) return 0;
        double harvestTier = stack.canHarvestBlock(Blocks.obsidian) ? 300.0
                : stack.canHarvestBlock(Blocks.diamond_ore) ? 200.0
                : stack.canHarvestBlock(Blocks.iron_ore) ? 100.0 : 0.0;
        int eff = level(stack, Enchantment.efficiency);
        double effBonus = eff > 0 ? (eff * eff + 1) : 0.0;
        return harvestTier + stack.getStrVsBlock(Blocks.stone) + effBonus
                + 0.25 * level(stack, Enchantment.unbreaking) + durability(stack);
    }

    public static double axe(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemAxe)) return 0;
        int eff = level(stack, Enchantment.efficiency);
        double effBonus = eff > 0 ? (eff * eff + 1) : 0.0;
        return stack.getStrVsBlock(Blocks.planks) + effBonus
                + 0.20 * level(stack, Enchantment.unbreaking) + durability(stack);
    }

    public static double shovel(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemSpade)) return 0;
        int eff = level(stack, Enchantment.efficiency);
        double effBonus = eff > 0 ? (eff * eff + 1) : 0.0;
        return stack.getStrVsBlock(Blocks.dirt) + effBonus
                + 0.15 * level(stack, Enchantment.unbreaking) + durability(stack);
    }

    public static double fishingRod(ItemStack stack) {
        return valid(stack) && stack.getItem() == Items.fishing_rod
                ? 1.0 + 0.10 * level(stack, Enchantment.unbreaking) + durability(stack) : 0;
    }

    public static double shears(ItemStack stack) {
        if (!valid(stack) || stack.getItem() != Items.shears) return 0;
        int eff = level(stack, Enchantment.efficiency);
        return 1.0 + (eff > 0 ? (eff * eff + 1) : 0.0) + durability(stack);
    }

    public static double food(ItemStack stack) {
        if (!valid(stack)) return 0;
        Item item = stack.getItem();
        if (!(item instanceof ItemFood) || item == Items.golden_apple || item == Items.rotten_flesh
                || item == Items.poisonous_potato || item == Items.spider_eye
                || (item == Items.fish && stack.getMetadata() == 3)) return 0;
        ItemFood food = (ItemFood) item;
        int heal = food.getHealAmount(stack);
        double sat = 2.0 * heal * food.getSaturationModifier(stack);
        double stackBonus = stack.getMaxStackSize() > 1 ? Math.min(stack.stackSize, 64) * 0.08 : -2.0;
        return heal + sat + stackBonus;
    }

    public static double throwable(ItemStack stack) {
        if (!valid(stack)) return 0;
        Item item = stack.getItem();
        if (item == Items.fishing_rod) return 32.0 + durability(stack);
        return item == Items.snowball || item == Items.egg ? stack.stackSize : 0;
    }

    public static double armor(ItemStack stack, int type, boolean projectileMode) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemArmor)) return 0;
        int remaining = stack.getMaxDamage() - stack.getItemDamage();
        if (stack.getMaxDamage() > 0 && remaining < 0) return 0;
        ItemArmor armor = (ItemArmor) stack.getItem();
        if (armor.armorType != type) return 0;
        double protection = level(stack, Enchantment.protection) * 2.1;
        int projectile = level(stack, Enchantment.projectileProtection);
        double utility = 0.45 * level(stack, Enchantment.featherFalling)
                + 0.30 * level(stack, Enchantment.depthStrider)
                + 0.20 * level(stack, Enchantment.thorns)
                + 0.15 * level(stack, Enchantment.unbreaking);
        return armor.damageReduceAmount * 4.0 + protection
                + projectile * (projectileMode ? 1.85 : 0.30)
                + utility + Math.min(Math.max(0, remaining), 1000) * 0.001;
    }

    /** Utility enchants that players deliberately keep alongside primary weapons/tools (e.g. KB stick/sword, Silk Touch, Fortune). */
    public static boolean hasKeepUtilityEnchant(ItemStack stack) {
        if (!valid(stack)) return false;
        return level(stack, Enchantment.knockback) >= 2
                || level(stack, Enchantment.silkTouch) > 0
                || level(stack, Enchantment.fortune) >= 2;
    }

    public static boolean isNegativePotion(ItemStack stack) {
        if (!valid(stack) || !(stack.getItem() instanceof ItemPotion)) return false;
        List<PotionEffect> effects = ((ItemPotion) stack.getItem()).getEffects(stack);
        if (effects == null || effects.isEmpty()) return false;
        boolean hasNegative = false;
        boolean hasPositive = false;
        for (PotionEffect effect : effects) {
            int id = effect.getPotionID();
            if (id == Potion.poison.id || id == Potion.harm.id || id == Potion.moveSlowdown.id
                    || id == Potion.weakness.id || id == Potion.wither.id
                    || id == Potion.blindness.id || id == Potion.hunger.id || id == Potion.digSlowdown.id) {
                hasNegative = true;
            } else {
                hasPositive = true;
            }
        }
        return hasNegative && !hasPositive;
    }

    public static boolean isJunk(ItemStack stack) {
        if (!valid(stack)) return false;
        Item item = stack.getItem();
        return item == Items.rotten_flesh || item == Items.poisonous_potato || item == Items.spider_eye
                || item == Items.wheat_seeds || item instanceof ItemHoe
                || isNegativePotion(stack);
    }

    private static boolean valid(ItemStack stack) {
        return stack != null && stack.stackSize > 0;
    }

    private static int level(ItemStack stack, Enchantment enchantment) {
        return EnchantmentHelper.getEnchantmentLevel(enchantment.effectId, stack);
    }

    private static double durability(ItemStack stack) {
        return stack.getMaxDamage() <= 0 ? 0 : 0.01 * (1.0 - stack.getItemDamage() / (double) stack.getMaxDamage());
    }
}
