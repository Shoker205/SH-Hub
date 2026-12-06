package com.example.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit non-destructive Room migrations.
 * v1 -> v2 introduces process log metadata, runtime environments, port allocations,
 * sync conflicts, device capabilities, project permissions, and access audit tables.
 */
object DatabaseMigrations {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `process_log_metadata` (
                    `id` TEXT NOT NULL,
                    `process_id` TEXT NOT NULL,
                    `log_file_path` TEXT NOT NULL,
                    `size_bytes` INTEGER NOT NULL,
                    `line_count` INTEGER NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`process_id`) REFERENCES `processes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_process_log_metadata_process_id` ON `process_log_metadata` (`process_id`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `device_capabilities` (
                    `id` TEXT NOT NULL,
                    `capability_key` TEXT NOT NULL,
                    `display_name` TEXT NOT NULL,
                    `is_supported` INTEGER NOT NULL,
                    `details_json` TEXT NOT NULL,
                    `checked_at` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_device_capabilities_capability_key` ON `device_capabilities` (`capability_key`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `project_permissions` (
                    `id` TEXT NOT NULL,
                    `project_id` TEXT NOT NULL,
                    `permission_key` TEXT NOT NULL,
                    `state` TEXT NOT NULL,
                    `granted_at` INTEGER,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_project_permissions_project_id_permission_key` ON `project_permissions` (`project_id`, `permission_key`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `access_audit` (
                    `id` TEXT NOT NULL,
                    `project_id` TEXT,
                    `actor_module` TEXT NOT NULL,
                    `action` TEXT NOT NULL,
                    `target_resource` TEXT NOT NULL,
                    `outcome` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_access_audit_project_id` ON `access_audit` (`project_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_access_audit_timestamp` ON `access_audit` (`timestamp`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `runtime_environments` (
                    `id` TEXT NOT NULL,
                    `runtime_id` TEXT NOT NULL,
                    `env_key` TEXT NOT NULL,
                    `env_value_or_placeholder` TEXT NOT NULL,
                    `secret_ref_id` TEXT,
                    `is_secret_backed` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`runtime_id`) REFERENCES `runtimes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`secret_ref_id`) REFERENCES `secret_references`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_runtime_environments_runtime_id_env_key` ON `runtime_environments` (`runtime_id`, `env_key`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_runtime_environments_secret_ref_id` ON `runtime_environments` (`secret_ref_id`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `port_allocations` (
                    `port` INTEGER NOT NULL,
                    `server_instance_id` TEXT,
                    `protocol` TEXT NOT NULL,
                    `is_reserved` INTEGER NOT NULL,
                    `allocated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`port`),
                    FOREIGN KEY(`server_instance_id`) REFERENCES `server_instances`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_port_allocations_server_instance_id` ON `port_allocations` (`server_instance_id`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sync_conflicts` (
                    `id` TEXT NOT NULL,
                    `workspace_id` TEXT NOT NULL,
                    `relative_path` TEXT NOT NULL,
                    `conflict_reason` TEXT NOT NULL,
                    `resolution_state` TEXT NOT NULL,
                    `detected_at` INTEGER NOT NULL,
                    `resolved_at` INTEGER,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`workspace_id`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sync_conflicts_workspace_id` ON `sync_conflicts` (`workspace_id`)",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
