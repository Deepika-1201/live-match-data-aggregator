package com.livematch.aggregator.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

/**
 * Opens the SQLite database file. Every setting that matters for correctness is set here, in
 * code, so nothing depends on a default.
 */
@Configuration(proxyBeanMethods = false)
public class DatabaseConfig {

    @Bean(destroyMethod = "close")
    public DataSource dataSource(AggregatorProperties properties) throws IOException {
        Path databaseFile = properties.database().path().toAbsolutePath().normalize();
        // SQLite creates the file but not the directories above it.
        Files.createDirectories(databaseFile.getParent());

        SQLiteConfig sqlite = new SQLiteConfig();
        // Write-ahead log: readers keep reading the last committed state while a write is in
        // progress, so the read API is never blocked by ingestion.
        sqlite.setJournalMode(SQLiteConfig.JournalMode.WAL);
        // A commit returns only after the data is flushed to disk. The webhook acknowledges
        // after commit, so an acknowledged delivery survives a crash or a power cut.
        sqlite.setSynchronous(SQLiteConfig.SynchronousMode.FULL);
        // Take the write lock when the transaction begins, not at its first write. Two
        // concurrent writers then queue at BEGIN instead of failing half way through.
        sqlite.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
        // How long a writer waits for the lock before giving up with SQLITE_BUSY.
        sqlite.setBusyTimeout(5_000);

        SQLiteDataSource sqliteDataSource = new SQLiteDataSource(sqlite);
        sqliteDataSource.setUrl("jdbc:sqlite:" + databaseFile);

        HikariConfig pool = new HikariConfig();
        pool.setPoolName("aggregator-sqlite");
        pool.setDataSource(sqliteDataSource);
        pool.setMaximumPoolSize(properties.database().poolSize());
        return new HikariDataSource(pool);
    }
}
