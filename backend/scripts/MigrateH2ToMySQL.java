import java.sql.*;
import java.util.*;

/** Offline migration into a pre-created, empty MySQL schema. Never writes to H2. */
public final class MigrateH2ToMySQL {
 private static final List<String> TABLES=List.of("app_user","opportunity","ecosystem_partner","ecosystem_import","solution","user_industry","login_session","opportunity_change","opportunity_follow_up","solution_rating","user_role_change","user_industry_change","user_enabled_change","user_account_event","operation_log","assistant_exchange","retired_username","calculator_limits");
 private static String required(String name){String s=System.getenv(name);if(s==null||s.isBlank())throw new IllegalArgumentException("Missing environment variable: "+name);return s;}
 private static List<String> columns(Connection c,String table) throws SQLException {
  try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT * FROM `"+table+"` WHERE 1=0")){var m=r.getMetaData();var result=new ArrayList<String>();for(int i=1;i<=m.getColumnCount();i++)result.add(m.getColumnName(i).toLowerCase(Locale.ROOT));return result;}
 }
 private static long count(Connection c,String table) throws SQLException {try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM `"+table+"`")){r.next();return r.getLong(1);}}

 private static void checkTables(Connection c) throws SQLException {
  Set<String> actual=new TreeSet<>();
  try(ResultSet r=c.getMetaData().getTables(c.getCatalog(),c.getSchema(),"%",new String[]{"TABLE","BASE TABLE"})){
   while(r.next()){String name=r.getString("TABLE_NAME").toLowerCase(Locale.ROOT);if(!name.equals("flyway_schema_history"))actual.add(name);}
  }
  Set<String> expected=new TreeSet<>(TABLES);
  if(!actual.equals(expected))throw new IllegalStateException("Schema table inventory differs; refusing incomplete migration. Actual="+actual+" expected="+expected);
 }
 public static void main(String[] args) throws Exception {
  if(!"EMPTY_TARGET_ONLY".equals(System.getenv("MIGRATION_CONFIRM")))throw new IllegalArgumentException("Set MIGRATION_CONFIRM=EMPTY_TARGET_ONLY after checking the isolated target.");
  String source=required("H2_MIGRATION_URL"),target=required("MYSQL_MIGRATION_URL");
  if(!source.matches("(?i)jdbc:h2:file:[^;]+;MODE=MySQL;DATABASE_TO_LOWER=TRUE;ACCESS_MODE_DATA=R"))throw new IllegalArgumentException("Source must be a read-only H2 file URL with the documented options only.");
  source += ";IFEXISTS=TRUE";
  if(!target.startsWith("jdbc:mysql://"))throw new IllegalArgumentException("Target must be MySQL.");
  try(Connection from=DriverManager.getConnection(source,"sa",""); Connection to=DriverManager.getConnection(target,required("MYSQL_USER"),required("MYSQL_PASSWORD"))){
   checkTables(from);checkTables(to);
   to.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
   to.setAutoCommit(false);
   try {
    Map<String,List<String>> schema=new LinkedHashMap<>();
    for(String table:TABLES){if(count(to,table)!=0)throw new IllegalStateException("Target table must be empty: "+table);var a=columns(from,table);var b=columns(to,table);if(!a.equals(b))throw new IllegalStateException("Column mismatch: "+table+" source="+a+" target="+b);schema.put(table,a);}
    for(var entry:schema.entrySet()){
     String table=entry.getKey();List<String> cols=entry.getValue();String names=String.join(",",cols.stream().map(c->"`"+c+"`").toList());String params=String.join(",",Collections.nCopies(cols.size(),"?"));long n=0;
     try(Statement s=from.createStatement();ResultSet r=s.executeQuery("SELECT "+names+" FROM `"+table+"`");PreparedStatement insert=to.prepareStatement("INSERT INTO `"+table+"` ("+names+") VALUES ("+params+")")){
      while(r.next()){for(int i=1;i<=cols.size();i++){Object value=r.getObject(i);if(value instanceof Blob blob)insert.setBytes(i,blob.getBytes(1,Math.toIntExact(blob.length())));else if(value instanceof Clob clob)insert.setString(i,clob.getSubString(1,Math.toIntExact(clob.length())));else insert.setObject(i,value);}insert.addBatch();n++;if(n%100==0)insert.executeBatch();}insert.executeBatch();
     }
     if(n!=count(to,table))throw new IllegalStateException("Count mismatch: "+table);
     System.out.println(table+": "+n+" rows copied");
    }
    to.commit();System.out.println("Migration committed. Independently verify row contents, attachments, permissions and backups before use.");
   }catch(Exception e){to.rollback();throw e;}
  }
 }
}
