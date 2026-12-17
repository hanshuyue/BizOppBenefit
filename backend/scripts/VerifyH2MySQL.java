import java.sql.*;
import java.util.*;
import java.security.*;
import java.nio.charset.StandardCharsets;

/** Compare row content without printing business data. */
public final class VerifyH2MySQL {
 private static final List<String> TABLES=List.of("app_user","opportunity","ecosystem_partner","ecosystem_import","solution","user_industry","login_session","opportunity_change","opportunity_follow_up","solution_rating","user_role_change","user_industry_change","user_enabled_change","user_account_event","operation_log","assistant_exchange","retired_username","calculator_limits");
 static String req(String n){String v=System.getenv(n);if(v==null||v.isBlank())throw new IllegalArgumentException("Missing "+n);return v;}
 static String hash(byte[] v)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v));}
 static List<Integer> types(Connection c,String table)throws Exception {try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT * FROM `"+table+"` WHERE 1=0")){var m=r.getMetaData();var out=new ArrayList<Integer>();for(int i=1;i<=m.getColumnCount();i++)out.add(m.getColumnType(i));return out;}}
 static List<String> rows(Connection c,String table,List<Integer> types)throws Exception {
  var hashes=new ArrayList<String>();try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT * FROM `"+table+"`")){
   while(r.next()){StringBuilder b=new StringBuilder();for(int i=1;i<=types.size();i++){
    int t=types.get(i-1);String value;
    if(t==Types.BLOB||t==Types.BINARY||t==Types.VARBINARY||t==Types.LONGVARBINARY){byte[] data=r.getBytes(i);value=data==null?"<NULL>":"B:"+hash(data);}
    else if(t==Types.BOOLEAN||t==Types.BIT){boolean v=r.getBoolean(i);value=r.wasNull()?"<NULL>":"bool:"+v;}
    else if(t==Types.TIMESTAMP||t==Types.TIMESTAMP_WITH_TIMEZONE){java.sql.Timestamp v=r.getTimestamp(i);value=v==null?"<NULL>":"time:"+v.toLocalDateTime();}
    else if(t==Types.DATE){java.sql.Date v=r.getDate(i);value=v==null?"<NULL>":"date:"+v.toLocalDate();}
    else {String v=r.getString(i);value=v==null?"<NULL>":"str:"+v;}
    b.append(value.length()).append(':').append(value).append(';');
   }hashes.add(hash(b.toString().getBytes(StandardCharsets.UTF_8)));}
  }Collections.sort(hashes);return hashes;
 }

 private static void checkTables(Connection c) throws SQLException {
  Set<String> actual=new TreeSet<>();
  try(ResultSet r=c.getMetaData().getTables(c.getCatalog(),c.getSchema(),"%",new String[]{"TABLE","BASE TABLE"})){
   while(r.next()){String name=r.getString("TABLE_NAME").toLowerCase(Locale.ROOT);if(!name.equals("flyway_schema_history"))actual.add(name);}
  }
  Set<String> expected=new TreeSet<>(TABLES);
  if(!actual.equals(expected))throw new IllegalStateException("Schema table inventory differs; refusing incomplete migration. Actual="+actual+" expected="+expected);
 }
 public static void main(String[] args)throws Exception{
  String source=req("H2_MIGRATION_URL");if(!source.matches("(?i)jdbc:h2:file:[^;]+;MODE=MySQL;DATABASE_TO_LOWER=TRUE;ACCESS_MODE_DATA=R"))throw new IllegalArgumentException("H2 source must use the documented read-only options");source += ";IFEXISTS=TRUE";
  try(Connection a=DriverManager.getConnection(source,"sa","");Connection b=DriverManager.getConnection(req("MYSQL_MIGRATION_URL"),req("MYSQL_USER"),req("MYSQL_PASSWORD"))){checkTables(a);checkTables(b);boolean ok=true;for(String table:TABLES){var type=types(a,table);var x=rows(a,table,type);var y=rows(b,table,type);boolean same=x.equals(y);ok &=same;System.out.println(table+": "+(same?"match":"DIFFERENT")+" ("+x.size()+" / "+y.size()+")");}if(!ok)System.exit(1);}
 }
}
