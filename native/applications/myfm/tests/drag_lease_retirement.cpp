// Standalone synthetic source owner. Production DragLeases remains the
// owner; only this fixture shortens its otherwise 30-minute deadline.
#define MYFM_DRAG_LEASE_FIXTURE
#include "../file_drag.hpp"
#include <cstdio>
int main(int argc,char**argv){
    QCoreApplication app(argc,argv);
    if(argc!=4&&argc!=5)return 2;
    const auto mode=argc==5?QString::fromLocal8Bit(argv[4]):QString();
    if(!mode.isEmpty()&&mode!=QStringLiteral("live")&&mode!=QStringLiteral("rejected")&&mode!=QStringLiteral("admission-refused")&&mode!=QStringLiteral("pre-create"))return 2;
    bool durationOk=false,countOk=false;
    const auto duration=QString::fromLocal8Bit(argv[2]).toLongLong(&durationOk);
    const int count=QString::fromLocal8Bit(argv[3]).toInt(&countOk);
    if(!durationOk||duration<100||duration>10000||!countOk||count<1||count>2||(!mode.isEmpty()&&count!=1))return 2;
    const auto core=QFileInfo(QString::fromLocal8Bit(argv[1])).absoluteFilePath();
    auto*manager=new DragLeases(&app);
    if(mode==QStringLiteral("pre-create")){
        bool gate=false;
        DragLease lease(core,[&](const QString&parent){
            const auto record=QJsonDocument(QJsonObject{{"parent",parent}}).toJson(QJsonDocument::Compact);
            gate=std::fwrite(record.constData(),1,size_t(record.size()),stdout)==size_t(record.size())&&
                std::fputc('\n',stdout)!=EOF&&std::fflush(stdout)==0&&std::getchar()=='\n';
            return gate;
        });
        if(!gate||lease.admitExport()||lease.preAdmissionResidual)return 8;
        std::puts("ARCHIVE_EXPORT_PARENT_SWITCH_REFUSED");return 0;
    }
    if(mode==QStringLiteral("admission-refused")){
        if(manager->begin(core))return 8;
        std::puts("ARCHIVE_EXPORT_PARENT_ADMISSION_REFUSED");return 0;
    }
    QList<std::shared_ptr<DragLease>> leases;
    for(int i=0;i<count;++i){
        auto lease=manager->begin(core);if(!lease)return 3;
        QFile file(lease->filePath("recipient.txt"));
        const QByteArray bytes="late recipient "+QByteArray::number(i);
        if(!file.open(QIODevice::WriteOnly|QIODevice::NewOnly)||file.write(bytes)!=bytes.size())return 4;
        file.close();lease->used=bytes.size();lease->nodes=1;
        if(mode!=QStringLiteral("rejected"))manager->finish(lease,true);
        leases.append(std::move(lease));
    }
    const auto now=DragLease::monotonicMs();if(now<0)return 5;
    QJsonArray records;
    for(auto&lease:leases){
        if(mode!=QStringLiteral("rejected"))lease->retireDeadline=now+duration;
        // Rejected export's synthetic future record is only the test's
        // expected path/clock; production cleanup uses immediate now.
        const auto record=lease->retirementRecord(now+duration);if(record.isEmpty())return 6;
        records.append(record);
    }
    const auto bytes=QJsonDocument(records).toJson(QJsonDocument::Compact);
    if(std::fwrite(bytes.constData(),1,size_t(bytes.size()),stdout)!=size_t(bytes.size()))return 7;
    if(!mode.isEmpty()){
        // Parent fixture reads the exact synthetic root, optionally changes
        // its privacy/parent, then releases this owner. The live production
        // cleanup function invokes the exact native checked helper.
        if(std::fputc('\n',stdout)==EOF||std::fflush(stdout)!=0||std::getchar()!='\n')return 7;
        const bool removed=leases[0]->cleanup();
        if(std::printf("ARCHIVE_LIVE_CLEANUP_RESULT %d\n",removed?1:0)<0||std::fflush(stdout)!=0)return 7;
        return 0;
    }
    if(std::fflush(stdout)!=0)return 7;
    // QCoreApplication destroys the real manager at scope exit. Its
    // detached helper must keep accepted URI data until the actual deadline.
    return 0;
}
