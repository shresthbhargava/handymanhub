package com.handymanhub;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The owner's decision: a customer rating is shown beside the mentor-verified
 * skills and never averaged, weighted or merged into them. So the modules that
 * make and carry those skills (scoring, assessment, passport) read no review:
 * not its classes, and not its table.
 */
class ReviewSeparationTest {

    private static final String[] SKILL_MODULES = {
            "com.handymanhub.scoring..", "com.handymanhub.assessment..", "com.handymanhub.passport.."};

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.handymanhub");

    @Test
    void skillModulesUseNoReviewClass() {
        noClasses().that().resideInAnyPackage(SKILL_MODULES)
                .should().dependOnClassesThat().haveNameMatching("com\\.handymanhub\\.marketplace\\..*Review.*")
                .check(CLASSES);
        noClasses().that().resideInAnyPackage(SKILL_MODULES)
                .should().dependOnClassesThat().haveNameMatching("com\\.handymanhub\\.marketplace\\..*(Rating|Feedback).*")
                .check(CLASSES);
    }

    @Test
    void skillModulesQueryNoReviewsTable() throws IOException {
        Pattern table = Pattern.compile("\\breviews\\b", Pattern.CASE_INSENSITIVE);
        List<String> readers;
        try (Stream<Path> files = Stream.of("scoring", "assessment", "passport")
                .map(module -> Path.of("src/main/java/com/handymanhub", module))
                .flatMap(ReviewSeparationTest::javaFiles)) {
            readers = files.filter(file -> table.matcher(read(file)).find()).map(Path::toString).toList();
        }
        assertEquals(List.of(), readers);
    }

    private static Stream<Path> javaFiles(Path dir) {
        try {
            return Files.walk(dir).filter(path -> path.toString().endsWith(".java"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
