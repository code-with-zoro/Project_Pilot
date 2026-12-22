import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import com.projectpilot.config.ai.CredentialVault;

public class UpgradeCheck {
    static String url="jdbc:postgresql://127.0.0.1:5432/";
    static String user,password;
    static CredentialVault vault;
    static List<String> snapshot(String database) throws Exception {
        var state=new ArrayList<String>();
        try(var c=DriverManager.getConnection(url+database,user,password); var s=c.createStatement()){
            for(var query:List.of("select * from accounts order by id","select id,owner_id,name,version from projects order by id",
                "select id,project_id,provider,purpose,model,base_url,encrypted_key,selected from ai_providers order by id")){
                int count=0,keys=0;
                try(var r=s.executeQuery(query)){
                    while(r.next()){
                        count++;
                        for(int i=1;i<=r.getMetaData().getColumnCount();i++)state.add(r.getString(i));
                        if(query.contains("ai_providers") && r.getString(7)!=null){
                            vault.decrypt(r.getString(7),r.getString(2)+"|"+r.getString(3)+"|"+r.getString(6));
                            keys++;
                        }
                    }
                }
                System.out.println(database+" rows="+count+" encrypted keys checked="+keys);
            }
        }
        return state;
    }
    public static void main(String[] args) throws Exception {
        var in=new Scanner(System.in);
        user=in.nextLine();password=in.nextLine();vault=new CredentialVault(in.nextLine());
        var original=snapshot("pilot");
        if(!original.equals(snapshot("rehearsal")))throw new IllegalStateException("Restore mismatch");
        var flyway=Flyway.configure().locations("classpath:db/migration","classpath:db/postgresql").dataSource(url+"rehearsal",user,password).load();
        System.out.println("Restored version "+flyway.info().current().getVersion());
        flyway.migrate();flyway.validate();
        var version=flyway.info().current().getVersion().toString();
        if(!original.equals(snapshot("rehearsal")) || !version.equals("16"))throw new IllegalStateException("Upgrade mismatch");
        System.out.println("Validated migration and identity preservation through "+version);
    }
}
