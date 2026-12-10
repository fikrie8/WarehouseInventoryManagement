<div align="center"> 

#### Sidenote 
</div>

* When I plan to use 2 different source of database, I cannot use the default Spring configuration because it will cause conflict.
* So, I need to create a file to configure manually how the Spring will connect, read, set and do all the db features.
* That's why I create AuthDbConfig and WarehouseDbConfig. Each of these config file is used to tell Spring how to connect each db with the apps.

# Dual-database Configuration Guide

### To have 2 db connected to the app, follow this guide.

## 1. Write the driver, url,username and password inside application.properties. Eg. like below :
```properties
     app.datasource.warehouse.driver-class-name=org.postgresql.Driver
     app.datasource.warehouse.url=${WAREHOUSE_DB_URL:jdbc:postgresql://localhost:5432/warehouse_db}
     app.datasource.warehouse.username=${WAREHOUSE_DB_USERNAME:postgres}
     app.datasource.warehouse.password=${WAREHOUSE_DB_PASSWORD:YourPassword}
```

### Each database should have its own setting.

## 2. Write the setting shared for both
```properties
     spring.jpa.show-sql=true
     spring.jpa.properties.hibernate.format_sql=true
```

## 3. Create a config file for each db. (AuthDbConfig, WarehouseDbConfig)

### For every config file, follow these steps:

   ### 1. Each file should import:
   * `ConfigurationProperties` - for SpringBoot reading .properties file
   * `DataSource` - for opening database connections
   * `EntityManagerFactory` - for translating Java objects into SQL
   * `PlatformTransactionManager` - for safely saving data
      
   ### 2. At the top of the class, make sure to have:
   ```java
      @Configuration
      @EnableTransactionManagement
      @EnableJpaRepositories(
          basePackages = "com.fikrie.warehub.repository.auth",
          entityManagerFactoryRef = "authEntityManagerFactory",
          transactionManagerRef = "authTransactionManager"
      )
      public class AuthDbConfig {
        //........
      }
   ```
   * `@Configuration` - Tells Spring Boot, "Read this class when the app starts up—it contains setup instructions (@Bean methods) for wiring up parts of the application."
   * `@EnableTransactionManagement` - Turns on Spring's safety net (@Transactional), ensuring that if a database save fails halfway through, everything rolls back cleanly instead of leaving half-written data.
   * `@EnableJpaRepositories` -This is the routing rule for the repositories:
     * `basePackages = "com.fikrie.warehub.repository.auth"`: "Watch every repository interface inside the repository.auth folder (like UserRepo)."
     * `entityManagerFactoryRef = "authEntityManagerFactory"`: "When UserRepo runs a query, use the MySQL translator we built below (authEntityManagerFactory)."
     * `transactionManagerRef = "authTransactionManager"`: "When UserRepo saves or deletes data, use the MySQL transaction manager (authTransactionManager)."
   
   ### 3. Write `@Primary` ontop of every `@Bean` inside the main db class.
   ```java
      @Primary
      @Bean
      @ConfigurationProperties("app.datasource.warehouse")
      public DataSourceProperties warehouseDataSourceProperties() {
            return new DataSourceProperties();
      }   
   ```   
   ### 4. Create a database
   * Some db like MySQL will automatically create a database and table if one doesn't exist.
   * You can do this by inserting the command in the properties file.
   * For MySQL, just put (`WarehouseInventoryManager?createDatabaseIfNotExist=true&allowPublicKeyRetrieval=true&useSSL=false`) inside the `app.datasource.auth.url=` after the `${AUTH_DB_URL:jdbc:mysql://localhost:3306/`
   * Example: `app.datasource.auth.url=${AUTH_DB_URL:jdbc:mysql://localhost:3306/WarehouseInventoryManager?createDatabaseIfNotExist=true&allowPublicKeyRetrieval=true&useSSL=false}`
   * Unlike MySQL, Postgres cannot automatically create a db and table that does not exist.
   * So, you need to write a code inside the config file to manually create it.
   * Use this code to check if there is an existing database, then create it if the db doesn't exist

   ```java 
        private void ensureDatabaseExists(DataSourceProperties props) {
            String targetUrl = props.getUrl();
            // Extract database name (e.g., "warehouse_db" from "jdbc:postgresql://localhost:5432/warehouse_db")
            int dbNameStartIndex = targetUrl.lastIndexOf('/') + 1;
            int dbNameEndIndex = targetUrl.indexOf('?', dbNameStartIndex);
            String dbName;
            if(dbNameEndIndex == -1) {
                dbName = targetUrl.substring(dbNameStartIndex);
            } else {
                dbName = targetUrl.substring(dbNameStartIndex, dbNameEndIndex);
            }
        
            // Connect to the default "postgres" maintenance database to create target DB if missing
            String adminUrl = targetUrl.substring(0, dbNameStartIndex) + "postgres";
        
            try (Connection conn = DriverManager.getConnection(adminUrl, props.getUsername(), props.getPassword());
                 PreparedStatement checkStmt = conn.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
                checkStmt.setString(1, dbName);
                try (ResultSet rs = checkStmt.executeQuery()) {
                    if (!rs.next()) {
                        try (Statement createStmt = conn.createStatement()) {
                            // Safe identifier quoting for database name
                            createStmt.executeUpdate("CREATE DATABASE \"" + dbName.replace("\"", "\"\"") + "\"");
                        }
                    }
                }
            } catch (Exception e) {
                throw new RuntimeException("Failed to auto-create PostgreSQL database: " + dbName, e);
            }
        }
   ```

   ### 5. Create a function to read the database address & password
   ```java
      @Bean
      @ConfigurationProperties("app.datasource.auth")
      public DataSourceProperties authDataSourceProperties() {
             return new DataSourceProperties();
      }
   ```
   * `@Bean` - Tells Spring to create this object once at startup and keep it ready in memory whenever another part of the app needs it.
   * `@ConfigurationProperties("app.datasource.auth")` - Automatically reads all lines starting with `app.datasource.auth` from `application.properties` (`.url, .username, .password, .driver-class-name`) and fills them into a `DataSourceProperties` object.
      
   ### 6. Create a function to handle opening the connection pool to db
   * For Postgres
   ```java
      @Primary
      @Bean
      public DataSource warehouseDataSource() {
            DataSourceProperties props = authDataSourceProperties();
            ensureDatabaseExists(props);
            return props.authDataSourceProperties().initializeDataSourceBuilder().build();
      }
   ```
   * For MySQL
   ```java
        @Bean
        public DataSource authDataSource() {
        return authDataSourceProperties().initializeDataSourceBuilder().build();
    }
   ```     
   * `DataSource` - Using the URL, username, and password from previous, this opens a connection pool (HikariCP) to the db server.
   * Notice how MySQL only need to do `initializeDataSourceBuilder().build()` while Postgres need to get the authDataSourceProperties, call a function to ensureDatabaseExist, then only call the `initializeDataSourceBuilder().build()`?
   * This is because MySQL can create a missing database automatically via its connection URL(`?createDatabaseIfNotExist=true`), while PostgreSQL does not support. It requires Java code (`ensureDatabaseExists()`) to create it before connecting.
   * For MySQL, the moment `initializeDataSourceBuilder().build()` connects to MySQL, the MySQL driver automatically creates `auth_crm_db` if it is missing. No extra Java helper needed.
   * For Postgres, If `warehouse_db` doesn't exist when `initializeDataSourceBuilder.build()` tries to connect, Postgres immediately crashes with `FATAL: database "warehouse_db" does not exist`.
   * That is why before calling `initializeDataSourceBuilder().build()`, it grabs `props`, runs `ensureDatabaseExists(props)` (which logs into PostgreSQL's built-in postgres lobby database and runs `CREATE DATABASE warehouse_db`), and then calls `props.initializeDataSourceBuilder().build()` once the database safely exists.

   ### 7. Setting Up the Java-to-DB Translator(Either MySQL/Oracle/PostGres)
   ```java
      @Bean
      public LocalContainerEntityManagerFactoryBean authEntityManagerFactory(
              EntityManagerFactoryBuilder builder,
              @Qualifier("authDataSource") DataSource dataSource) {

              Map<String, Object> properties = new HashMap<>();
              properties.put("hibernate.hbm2ddl.auto", "update");
              properties.put("hibernate.dialect", "org.hibernate.dialect.MySQLDialect");

              return builder
                  .dataSource(dataSource)
                  .packages("com.fikrie.warehub.model.auth")
                  .persistenceUnit("auth")
                  .properties(properties)
                  .build();
      }
   ```
   * `@Qualifier("authDataSource") DataSource dataSource`: Now that the app has two databases (`warehouseDataSource` and `authDataSource`), `@Qualifier("authDataSource")` prevents Spring from getting confused and ensures it plugs the correct db connection into this method.
   * `properties.put("hibernate.hbm2ddl.auto", "update")`: Tells Hibernate to inspect the Java classes and automatically create or update the matching tables in MySQL on startup.
   * `properties.put("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")`: Tells Hibernate to speak MySQL's exact SQL grammar (instead of PostgreSQL's grammar) when generating queries for this database.
   * `.packages("com.fikrie.warehub.model.auth")`: Tells Hibernate, "Only look at `@Entity` classes inside `model.auth` (like `Users.java`) when creating tables in MySQL. Ignore `Inventory`, `Inbound`, and `Outbound`"
   * `.persistenceUnit("auth")`: Gives this Hibernate engine a unique label (`"auth"`) so it shows up clearly in error logs if anything ever goes wrong.

   ### 8. Create the Transaction Manager
   ```java
      @Bean
      public PlatformTransactionManager authTransactionManager(
              @Qualifier("authEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
      return new JpaTransactionManager(entityManagerFactory);
      }
   ```
   * `JpaTransactionManager`: Wraps every database write operation in a safe transaction (BEGIN → SAVE → COMMIT, or ROLLBACK if an error occurs)