package harness.persistence.task;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import harness.application.task.TaskSnapshot;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonTaskRepositorySchemaMigrationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldReadLegacyTaskFileAndWriteVersionTwoOnNextSave() throws Exception {
        Path storage = temporaryDirectory.resolve("tasks.json");
        TaskSnapshot original = TaskSnapshot.create(
                UUID.randomUUID(), RunMode.PLAN, "Existing task stored with schema version one");

        JsonTaskRepository initialRepository = new JsonTaskRepository(storage);
        initialRepository.save(original);

        ObjectMapper mapper = new ObjectMapper();
        ObjectNode legacyDocument = (ObjectNode) mapper.readTree(Files.readString(storage));
        legacyDocument.put("schemaVersion", JsonTaskRepository.LEGACY_SCHEMA_VERSION);
        Files.writeString(storage, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(legacyDocument));

        JsonTaskRepository migratedRepository = new JsonTaskRepository(storage);
        assertEquals(original, migratedRepository.findById(original.id()).orElseThrow(),
                "A schema version one task snapshot must remain readable");

        TaskSnapshot updated = original.withResponse("Saved after schema migration");
        migratedRepository.save(updated);
        TaskSnapshot interrupted = TaskSnapshot.create(
                UUID.randomUUID(), RunMode.AGENT, "Persist interruption state")
                .markInterrupted("Interrupted after simulated restart; not resumed automatically");
        migratedRepository.save(interrupted);

        JsonNode persisted = mapper.readTree(Files.readString(storage));
        assertEquals(JsonTaskRepository.CURRENT_SCHEMA_VERSION, persisted.path("schemaVersion").intValue());
        JsonTaskRepository restartedRepository = new JsonTaskRepository(storage);
        assertEquals(updated, restartedRepository.findById(original.id()).orElseThrow());
        assertEquals(interrupted, restartedRepository.findById(interrupted.id()).orElseThrow(),
                "The new INTERRUPTED enum values must round-trip in schema version two");
    }

    @Test
    void shouldNotRewriteLegacyTaskFileUntilFirstRealSave() throws Exception {
        Path storage = temporaryDirectory.resolve("tasks.json");
        TaskSnapshot original = TaskSnapshot.create(
                UUID.randomUUID(), RunMode.PLAN, "Task stored with schema version one");

        JsonTaskRepository initialRepository = new JsonTaskRepository(storage);
        initialRepository.save(original);

        ObjectMapper mapper = new ObjectMapper();
        ObjectNode legacyDocument = (ObjectNode) mapper.readTree(Files.readString(storage));
        legacyDocument.put("schemaVersion", JsonTaskRepository.LEGACY_SCHEMA_VERSION);
        String legacyContent = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(legacyDocument);
        Files.writeString(storage, legacyContent);

        JsonTaskRepository readingRepository = new JsonTaskRepository(storage);
        assertEquals(original, readingRepository.findById(original.id()).orElseThrow(),
                "A schema version one task snapshot must remain readable");
        assertEquals(legacyContent, Files.readString(storage),
                "Constructing the repository over a schema version one file must not rewrite it");
        assertEquals(JsonTaskRepository.LEGACY_SCHEMA_VERSION,
                mapper.readTree(Files.readString(storage)).path("schemaVersion").intValue(),
                "The stored schema version must remain one until a real save happens");

        readingRepository.save(original.withResponse("First save after reading a legacy file"));
        assertEquals(JsonTaskRepository.CURRENT_SCHEMA_VERSION,
                mapper.readTree(Files.readString(storage)).path("schemaVersion").intValue(),
                "The first real save after reading a legacy file must persist the current schema version two");
    }
}
