package com.example.opportunity;

import java.nio.file.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class EcosystemImport implements ApplicationRunner {
 private final JdbcTemplate db; private final TransactionTemplate tx;
 EcosystemImport(JdbcTemplate db,TransactionTemplate tx){this.db=db;this.tx=tx;}
 public void run(ApplicationArguments args) throws Exception {
  String source="dict-secondary-202607";
  Integer count=db.queryForObject("select count(*) from ecosystem_import where source_key=?",Integer.class,source);
  if(count!=null && count>0)return;
  Path file=Path.of("data/partner/partner-catalog.xlsx");
  if(!Files.isRegularFile(file)) throw new IllegalStateException("合作伙伴清单文件不存在: "+file);
  try(var input=Files.newInputStream(file);var workbook=new XSSFWorkbook(input)) {
   var sheet=workbook.getSheetAt(0); var formatter=new DataFormatter();
   tx.executeWithoutResult(status->{
    Integer imported=db.queryForObject("select count(*) from ecosystem_import where source_key=?",Integer.class,source);
    if(imported!=null && imported>0)return;
    for(int i=2;i<=sheet.getLastRowNum();i++){
     var row=sheet.getRow(i);if(row==null)continue;
     String number=formatter.formatCellValue(row.getCell(0)).trim(),level=formatter.formatCellValue(row.getCell(1)).trim(),name=formatter.formatCellValue(row.getCell(2)).trim(),industry=formatter.formatCellValue(row.getCell(3)).trim(),scene=formatter.formatCellValue(row.getCell(4)).trim();
     if(!name.isBlank()) db.update("insert into ecosystem_partner(source_number,library_level,partner_name,industry,scene) values(?,?,?,?,?)",number,level,name,industry,scene);
    }
    db.update("insert into ecosystem_import(source_key) values(?)",source);
   });
  }
 }
}
