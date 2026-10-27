package gielinor.builder;

import java.nio.file.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public final class WorldDrawingIdentityTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    @Test public void noticesChangedNestedAndNewClasses() throws Exception {
        Path classes = temporary.newFolder().toPath();
        Files.createDirectories(classes.resolve("gielinor/builder"));
        Path nested = classes.resolve("gielinor/builder/Renderer$Canvas.class");
        Files.writeString(nested, "first bytecode");
        String first = WorldArtBuilder.codeIdentity(classes);
        assertEquals(first, WorldArtBuilder.codeIdentity(classes));
        Files.writeString(nested, "changed bytecode");
        assertNotEquals(first, WorldArtBuilder.codeIdentity(classes));
        Files.writeString(nested, "first bytecode");
        Files.writeString(classes.resolve("gielinor/builder/NewDependency.class"), "new bytecode");
        assertNotEquals(first, WorldArtBuilder.codeIdentity(classes));
    }
    @Test public void noticesChangedPackagedCodeAndRefusesMissingCode() throws Exception {
        Path jar = temporary.newFile("builder.jar").toPath();Files.writeString(jar, "first artifact");
        String first = WorldArtBuilder.codeIdentity(jar);
        Files.writeString(jar, "updated artifact");assertNotEquals(first, WorldArtBuilder.codeIdentity(jar));
        assertThrows(Exception.class, () -> WorldArtBuilder.codeIdentity(jar.resolveSibling("missing")));
        assertThrows(Exception.class, () -> WorldArtBuilder.codeIdentity(temporary.newFolder().toPath()));
    }
}
