import com.example.data.repository.Transit;
import java.time.LocalDate;
import java.io.*;
/** Generate per-departure service days using the same rules as the Android client. */
class CalendarExport {
    public static void main(String[] args)throws Exception {
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in,"UTF-8"));
        String line;
        while((line=in.readLine())!=null){
            String[] item=line.split("\t",-1);
            StringBuilder days=new StringBuilder();
            for(int d=1;d<=7;d++)
                if(Transit.runs(item[0],item[1],LocalDate.of(2026,1,4+d)))days.append(d);
            System.out.println(days);
        }
    }
}
