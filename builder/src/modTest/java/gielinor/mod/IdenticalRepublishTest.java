package gielinor.mod;

import com.google.gson.JsonObject;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public final class IdenticalRepublishTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void republishedWorldKeepsThePlayersReadyStamp() throws Exception {
        Path root = temporary.getRoot().toPath(), stage = root.resolve("stage");
        Files.createDirectories(stage.resolve("common/media"));
        Path layout = stage.resolve("common/media/layout.txt");
        Files.writeString(layout, "same map");
        var payload = new JsonObject();
        payload.addProperty("common/media/layout.txt", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(layout))));
        var receipt = new JsonObject();receipt.add("payloadSHA256", payload);
        Files.writeString(stage.resolve("validation-receipt.json"), receipt.toString());
        // Exercise the real exporter across the builder/mod module boundary.
        Class<?> recipe = Class.forName("gielinor.builder.WorldRecipe");
        var write = recipe.getDeclaredMethod("writeRecipes", Path.class, List.class, BitSet.class);
        write.setAccessible(true);write.invoke(null, stage.resolve("world-recipe.bin"), List.of("carrier"), new BitSet());
        var export = recipe.getDeclaredMethod("export", Path.class, Path.class, String.class);export.setAccessible(true);
        Files.writeString(stage.resolve("world-status.json"), "{\"completeCells\":165,\"emittedRegions\":660,\"haloDifferences\":0,\"inputFingerprint\":\"first\",\"derivedSpriteVariantsAdded\":108}");
        Path first = root.resolve("first"), second = root.resolve("second");
        export.invoke(null, stage, first, "a".repeat(64));
        Path builder = root.resolve("builder.jar"), game = root.resolve("game.jar"), stamp = root.resolve("built-by.txt");
        Files.writeString(builder, "unchanged builder");Files.writeString(game, "unchanged game");
        String installed = ContentFingerprint.calculate(builder, first.resolve("package.json"), game);
        Files.writeString(stamp, installed + "\n");
        Files.writeString(stage.resolve("world-status.json"), "{\"completeCells\":165,\"emittedRegions\":660,\"haloDifferences\":0,\"inputFingerprint\":\"republished\",\"derivedSpriteVariantsAdded\":0}");
        export.invoke(null, stage, second, "a".repeat(64));
        Files.setLastModifiedTime(builder, FileTime.fromMillis(1000));
        Files.setLastModifiedTime(second.resolve("package.json"), FileTime.fromMillis(2000));
        String republished = ContentFingerprint.calculate(builder, second.resolve("package.json"), game);
        assertEquals(installed, republished);
        assertTrue("The game's ready/rebuild decision must accept the installed stamp", ContentFingerprint.matchesStamp(stamp, republished));
        Files.writeString(second.resolve("package.json"), Files.readString(second.resolve("package.json")) + "changed");
        assertFalse(ContentFingerprint.matchesStamp(stamp, ContentFingerprint.calculate(builder, second.resolve("package.json"), game)));
    }
}
