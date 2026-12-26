// Standalone synthetic source owner. Production DragLeases remains the
// owner; only this fixture shortens its otherwise 30-minute deadline.
#include "../file_drag.hpp"
#include <cstdio>
int main(int argc,char**argv){
    QCoreApplication app(argc,argv);
    if(argc!=4)return 2;
    bool durationOk=false,countOk=false;
    const auto duration=QString::fromLocal8Bit(argv[2]).toLongLong(&durationOk);
    const int count=QString::fromLocal8Bit(argv[3]).toInt(&countOk);
    if(!durationOk||duration<100||duration>10000||!countOk||count<1||count>2)return 2;
    const auto core=QFileInfo(QString::fromLocal8Bit(argv[1])).absoluteFilePath();
    auto*manager=new DragLeases(&app);
    QList<std::shared_ptr<DragLease>> leases;
    for(int i=0;i<count;++i){
        auto lease=manager->begin(core);if(!lease)return 3;
        QFile file(lease->dir.filePath("recipient.txt"));
        const QByteArray bytes="late recipient "+QByteArray::number(i);
        if(!file.open(QIODevice::WriteOnly|QIODevice::NewOnly)||file.write(bytes)!=bytes.size())return 4;
        file.close();lease->used=bytes.size();lease->nodes=1;
        manager->finish(lease,true);leases.append(std::move(lease));
    }
    const auto now=DragLease::monotonicMs();if(now<0)return 5;
    QJsonArray records;
    for(auto&lease:leases){
        lease->retireDeadline=now+duration;
        const auto record=lease->retirementRecord();if(record.isEmpty())return 6;
        records.append(record);
    }
    const auto bytes=QJsonDocument(records).toJson(QJsonDocument::Compact);
    if(std::fwrite(bytes.constData(),1,size_t(bytes.size()),stdout)!=size_t(bytes.size())||std::fflush(stdout)!=0)return 7;
    // QCoreApplication destroys the real manager at scope exit. Its
    // detached helper must keep accepted URI data until the actual deadline.
    return 0;
}
